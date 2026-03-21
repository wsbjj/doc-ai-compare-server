package fun.bujj.docaicompareserver.service.biz;

import com.github.difflib.DiffUtils;
import com.github.difflib.patch.AbstractDelta;
import com.github.difflib.patch.Chunk;
import com.github.difflib.patch.DeltaType;
import com.github.difflib.patch.Patch;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.hwpf.converter.WordToHtmlConverter;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.stereotype.Service;
import org.w3c.dom.Document;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
public class DocDiffService {

    /**
     * 对比两个 Word 文件（.doc / .docx），返回 HTML 差异报告
     */
    public String compareDocFiles(InputStream fileA, String fileAName, InputStream fileB, String fileBName) {
        // 1. 将两个文档都转为 HTML 字符串
        String htmlA = convertWordToHtml(fileA, fileAName);
        String htmlB = convertWordToHtml(fileB, fileBName);

        // 2. 将 HTML 拆解为 Token 列表 (标签 vs 文本)
        List<String> tokensA = tokenizeHtml(htmlA);
        List<String> tokensB = tokenizeHtml(htmlB);

        // 3. 计算差异 (Diff)
        Patch<String> patch = DiffUtils.diff(tokensA, tokensB);

        // 4. 根据差异重组 HTML
        return rebuildHtml(tokensA, patch);
    }

    /**
     * 辅助方法：POI Word 转 HTML
     */
    private String convertWordToHtml(InputStream inputStream, String originalFilename) {
        try {
            if (originalFilename != null && originalFilename.toLowerCase().endsWith(".pdf")) {
                return convertPdfToHtml(inputStream);
            }
            if (originalFilename != null && originalFilename.toLowerCase().endsWith(".docx")) {
                return convertDocxToHtml(inputStream);
            }

            return convertDocToHtml(inputStream);
        } catch (Exception e) {
            log.error("Word 转 HTML 失败", e);
            throw new RuntimeException("文件解析失败: " + e.getMessage());
        }
    }

    /**
     * .doc Word 转 HTML
     */
    private String convertDocToHtml(InputStream inputStream) throws Exception {
        HWPFDocument wordDocument = new HWPFDocument(inputStream);
        Document document = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
        WordToHtmlConverter wordToHtmlConverter = new WordToHtmlConverter(document);

        // 配置图片内嵌
        wordToHtmlConverter.setPicturesManager((content, pictureType, suggestedName, widthInches, heightInches) -> {
            return "data:image/" + pictureType.getExtension() + ";base64," +
                    java.util.Base64.getEncoder().encodeToString(content);
        });

        wordToHtmlConverter.processDocument(wordDocument);
        Document htmlDocument = wordToHtmlConverter.getDocument();

        return transformDocumentToString(htmlDocument);
    }

    /**
     * .docx 仅抽取文本生成基础 HTML（用于 diff token 化）
     */
    private String convertDocxToHtml(InputStream inputStream) throws Exception {
        try (XWPFDocument xwpfDocument = new XWPFDocument(inputStream);
                XWPFWordExtractor extractor = new XWPFWordExtractor(xwpfDocument)) {

            String text = extractor.getText();
            if (text == null || text.isBlank()) {
                return "<div></div>";
            }

            StringBuilder sb = new StringBuilder();
            sb.append("<div>");
            String[] lines = text.split("\\R");
            for (String line : lines) {
                if (line == null) {
                    continue;
                }
                String trimmed = line.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                sb.append("<p>").append(escapeHtml(trimmed)).append("</p>");
            }
            sb.append("</div>");
            return sb.toString();
        }
    }

    /**
     * .pdf 提取文本后生成“基础 HTML”，用于 diff token 化
     */
    private String convertPdfToHtml(InputStream inputStream) throws Exception {
        byte[] bytes = inputStream.readAllBytes();
        try (PDDocument pdf = Loader.loadPDF(bytes)) {
            PDFTextStripper stripper = new PDFTextStripper();
            String text = stripper.getText(pdf);
            if (text == null || text.isBlank()) {
                return "<div></div>";
            }

            StringBuilder sb = new StringBuilder();
            sb.append("<div>");
            String[] lines = text.split("\\R");
            for (String line : lines) {
                if (line == null) {
                    continue;
                }
                String trimmed = line.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                sb.append("<p>").append(escapeHtml(trimmed)).append("</p>");
            }
            sb.append("</div>");
            return sb.toString();
        }
    }

    /**
     * 【优化抽取的方法】将 DOM Document 对象转换为 HTML 字符串
     */
    private String transformDocumentToString(Document document) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DOMSource domSource = new DOMSource(document);
        StreamResult streamResult = new StreamResult(out);

        TransformerFactory tf = TransformerFactory.newInstance();
        Transformer serializer = tf.newTransformer();

        // 设置输出属性
        serializer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
        serializer.setOutputProperty(OutputKeys.INDENT, "yes");
        serializer.setOutputProperty(OutputKeys.METHOD, "html");

        // 执行转换
        serializer.transform(domSource, streamResult);

        // 显式指定字符集，防止不同操作系统下出现乱码
        return out.toString(StandardCharsets.UTF_8);
    }

    /**
     * 核心算法 1: HTML 分词器
     */
    private List<String> tokenizeHtml(String html) {
        List<String> tokens = new ArrayList<>();
        // 正则逻辑：匹配 标签 OR 空白 OR 单词
        Pattern pattern = Pattern.compile("(<[^>]+>)|(\\s+)|([^<>\\s]+)");
        Matcher matcher = pattern.matcher(html);

        while (matcher.find()) {
            tokens.add(matcher.group());
        }
        return tokens;
    }

    /**
     * 核心算法 2: 重组 HTML
     */
    private String rebuildHtml(List<String> originalTokens, Patch<String> patch) {
        StringBuilder sb = new StringBuilder();

        // 1. 注入 CSS 样式
        sb.append("<style>");
        sb.append(".diff-del { background-color: #ffe6e6; color: #cc0000; text-decoration: line-through; }");
        sb.append(".diff-add { background-color: #e6ffec; color: #008000; font-weight: bold; }");
        sb.append("table { border-collapse: collapse; width: 100%; }");
        sb.append("td, th { border: 1px solid #ddd; padding: 4px; }");
        sb.append("</style>");

        List<AbstractDelta<String>> deltas = patch.getDeltas();
        deltas.sort((d1, d2) -> Integer.compare(d1.getSource().getPosition(), d2.getSource().getPosition()));

        int lastIndex = 0;

        for (AbstractDelta<String> delta : deltas) {
            Chunk<String> source = delta.getSource();
            Chunk<String> target = delta.getTarget();

            // 填补无变化的内容
            for (int i = lastIndex; i < source.getPosition(); i++) {
                sb.append(originalTokens.get(i));
            }

            // 处理差异
            if (delta.getType() == DeltaType.DELETE) {
                appendDeleted(sb, source.getLines());
            } else if (delta.getType() == DeltaType.INSERT) {
                appendInserted(sb, target.getLines());
            } else if (delta.getType() == DeltaType.CHANGE) {
                appendDeleted(sb, source.getLines());
                appendInserted(sb, target.getLines());
            }

            lastIndex = source.getPosition() + source.size();
        }

        // 补全剩余的内容
        for (int i = lastIndex; i < originalTokens.size(); i++) {
            sb.append(originalTokens.get(i));
        }

        return sb.toString();
    }

    private void appendDeleted(StringBuilder sb, List<String> tokens) {
        for (String token : tokens) {
            if (isTag(token)) {
                if (token.startsWith("<img")) {
                    sb.append("<span class='diff-del'>").append(token).append("</span>");
                }
            } else {
                sb.append("<span class='diff-del'>").append(token).append("</span>");
            }
        }
    }

    private void appendInserted(StringBuilder sb, List<String> tokens) {
        for (String token : tokens) {
            if (isTag(token)) {
                sb.append(token);
            } else {
                sb.append("<span class='diff-add'>").append(token).append("</span>");
            }
        }
    }

    private boolean isTag(String token) {
        return token.startsWith("<") && token.endsWith(">");
    }

    private String escapeHtml(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}
