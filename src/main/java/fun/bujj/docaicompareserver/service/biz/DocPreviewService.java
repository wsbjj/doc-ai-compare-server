package fun.bujj.docaicompareserver.service.biz;

import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.hwpf.converter.WordToHtmlConverter;
import org.springframework.stereotype.Service;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;

@Slf4j
@Service
public class DocPreviewService {

    /**
     * 将 Word 文档（.doc / .docx）转换为纯净的 HTML 字符串
     */
    public String convertWordToHtml(InputStream inputStream, String originalFilename) {
        try {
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
     * 将 .doc（Word 97-2003）转换为 HTML
     */
    public String convertDocToHtml(InputStream inputStream) throws Exception {
        HWPFDocument wordDocument = new HWPFDocument(inputStream);
        org.w3c.dom.Document document = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
        WordToHtmlConverter wordToHtmlConverter = new WordToHtmlConverter(document);
        wordToHtmlConverter.processDocument(wordDocument);
        org.w3c.dom.Document htmlDocument = wordToHtmlConverter.getDocument();
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        javax.xml.transform.Source domSource = new DOMSource(htmlDocument);
        StreamResult streamResult = new StreamResult(out);

        TransformerFactory tf = TransformerFactory.newInstance();
        Transformer serializer = tf.newTransformer();
        serializer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
        serializer.setOutputProperty(OutputKeys.INDENT, "yes");
        serializer.setOutputProperty(OutputKeys.METHOD, "html");
        serializer.transform(domSource, streamResult);

        return out.toString();
    }

    /**
     * 将 .docx 转换为“基础 HTML”（用于预览/差异算法 Token 化）
     *
     * 说明：POI 可稳定抽取文本，但样式/图片完整保留需要额外库支持。
     */
    private String convertDocxToHtml(InputStream inputStream) throws Exception {
        try (XWPFDocument xwpfDocument = new XWPFDocument(inputStream);
                XWPFWordExtractor extractor = new XWPFWordExtractor(xwpfDocument)) {

            String text = extractor.getText(); // 通常包含换行
            if (text == null || text.isBlank()) {
                return "<div></div>";
            }

            StringBuilder sb = new StringBuilder();
            sb.append("<div>");

            // 用换行做段落，保留一定结构方便前端展示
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

    /**
     * 将 .pdf 转换为“基础 HTML”（用于预览/差异算法 Token 化）
     *
     * 说明：这里优先提取文字层生成段落 HTML；如果你的 PDF 是纯扫描件，可能需要 OCR 才能得到更多可比内容。
     */
    public String convertPdfToHtml(InputStream inputStream) {
        try {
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
        } catch (Exception e) {
            log.error("PDF转HTML失败", e);
            throw new RuntimeException("文件解析失败: " + e.getMessage());
        }
    }

    // /**
    // * 核心高亮逻辑：分片匹配
    // */
    // public String highlightHtml(String originalHtml,
    // List<DocCompareResponseVO.SegmentAnalysis> segments, String type) {
    // if (segments == null || segments.isEmpty()) return originalHtml;
    //
    // // 1. 解析 HTML
    // Document doc = Jsoup.parse(originalHtml);
    // Element body = doc.body();
    // if (body == null) return originalHtml;
    //
    // // 2. 准备所有的高亮任务 (Tasks)
    // List<TextMatcherUtils.HighlightTask> allTasks = new ArrayList<>();
    //
    // for (DocCompareResponseVO.SegmentAnalysis item : segments) {
    // String targetText = "A".equals(type) ? item.getTextA() : item.getTextB();
    // if (targetText == null || targetText.length() < 2) continue;
    //
    // String className = getHighlightClass(item.getRiskLevel());
    // String baseId = "highlight-" + type + "-" + item.getId();
    //
    // // === 调用工具类：切分长文本 ===
    // List<String> chunks = TextMatcherUtils.splitToChunks(targetText);
    //
    // for (int i = 0; i < chunks.size(); i++) {
    // // 为每个切片创建一个任务，ID 递增
    // allTasks.add(new TextMatcherUtils.HighlightTask(
    // chunks.get(i),
    // className,
    // baseId + "-" + i
    // ));
    // }
    // }
    //
    // // 3. 调用工具类：执行批量 DOM 替换
    // TextMatcherUtils.performBatchHighlight(body, allTasks);
    //
    // return doc.outerHtml();
    // }
    //
    // /**
    // * 根据风险等级获取 Tailwind 样式类 (业务逻辑保留在 Service)
    // */
    // private String getHighlightClass(String riskLevel) {
    // String risk = riskLevel != null ? riskLevel.toUpperCase() : "";
    // if (risk.contains("HIGH") || risk.contains("高")) {
    // return "bg-red-200 text-red-900 border-b-2 border-red-400";
    // } else if (risk.contains("MEDIUM") || risk.contains("中")) {
    // return "bg-orange-200 text-orange-900 border-b-2 border-orange-400";
    // } else if (risk.contains("LOW") || risk.contains("低") ||
    // risk.contains("SAFE")) {
    // return "bg-green-200 text-green-900 border-b-2 border-green-400";
    // }
    // return "bg-gray-200";
    // }
}
