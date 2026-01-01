package fun.bujj.docaicompareserver.service;

import com.github.difflib.DiffUtils;
import com.github.difflib.patch.AbstractDelta;
import com.github.difflib.patch.Chunk;
import com.github.difflib.patch.DeltaType;
import com.github.difflib.patch.Patch;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.hwpf.converter.WordToHtmlConverter;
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
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
public class DocDiffService {

    /**
     * 对比两个 Doc 文件，返回保留格式的 HTML 差异报告
     */
    public String compareDocFiles(InputStream fileA, InputStream fileB) {
        // 1. 将两个文档都转为 HTML 字符串
        String htmlA = convertDocToHtml(fileA);
        String htmlB = convertDocToHtml(fileB);

        // 2. 将 HTML 拆解为 Token 列表 (标签 vs 文本)
        List<String> tokensA = tokenizeHtml(htmlA);
        List<String> tokensB = tokenizeHtml(htmlB);

        // 3. 计算差异 (Diff)
        Patch<String> patch = DiffUtils.diff(tokensA, tokensB);

        // 4. 根据差异重组 HTML
        return rebuildHtml(tokensA, patch);
    }

    /**
     * 辅助方法：POI Word 转 HTML (复用你之前的逻辑)
     */
    private String convertDocToHtml(InputStream inputStream) {
        try {
            HWPFDocument wordDocument = new HWPFDocument(inputStream);
            Document document = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
            WordToHtmlConverter wordToHtmlConverter = new WordToHtmlConverter(document);

            // 配置图片内嵌 (重要：否则图片无法显示)
            wordToHtmlConverter.setPicturesManager((content, pictureType, suggestedName, widthInches, heightInches) -> {
                return "data:image/" + pictureType.getExtension() + ";base64," +
                        java.util.Base64.getEncoder().encodeToString(content);
            });

            wordToHtmlConverter.processDocument(wordDocument);
            Document htmlDocument = wordToHtmlConverter.getDocument();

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
        } catch (Exception e) {
            log.error("DOC转HTML失败", e);
            throw new RuntimeException("文件解析失败");
        }
    }

    /**
     * 核心算法 1: HTML 分词器
     * 将 HTML 切割为：标签、单词、标点、空白
     */
    private List<String> tokenizeHtml(String html) {
        List<String> tokens = new ArrayList<>();
        // 正则逻辑：
        // 1. <[^>]+>  匹配 HTML 标签 (如 <div>, </span>)
        // 2. \s+      匹配空白字符
        // 3. [^<>\s]+ 匹配普通文本单词
        Pattern pattern = Pattern.compile("(<[^>]+>)|(\\s+)|([^<>\\s]+)");
        Matcher matcher = pattern.matcher(html);

        while (matcher.find()) {
            tokens.add(matcher.group());
        }
        return tokens;
    }

    /**
     * 核心算法 2: 重组 HTML
     * 根据 Diff 结果，把 tokensA 变成带高亮的最终 HTML
     */
    private String rebuildHtml(List<String> originalTokens, Patch<String> patch) {
        StringBuilder sb = new StringBuilder();

        // 1. 注入 CSS 样式
        sb.append("<style>");
        sb.append(".diff-del { background-color: #ffe6e6; color: #cc0000; text-decoration: line-through; }");
        sb.append(".diff-add { background-color: #e6ffec; color: #008000; font-weight: bold; }");
        sb.append("table { border-collapse: collapse; width: 100%; }");
        sb.append("td, th { border: 1px solid #ddd; padding: 4px; }"); // 简单修复表格样式
        sb.append("</style>");

        List<AbstractDelta<String>> deltas = patch.getDeltas();
        // 按位置排序，防止乱序
        deltas.sort((d1, d2) -> Integer.compare(d1.getSource().getPosition(), d2.getSource().getPosition()));

        int lastIndex = 0;

        for (AbstractDelta<String> delta : deltas) {
            Chunk<String> source = delta.getSource(); // 原文片段
            Chunk<String> target = delta.getTarget(); // 新文片段

            // 1.把差异点之前的“无变化”内容填进去
            // (注意：这里我们用新文档的结构吗？为了显示删除的内容，我们基于 Source 推进，但遇到 Tag 需要特殊处理)
            // 简单策略：遍历原始 Tokens
            for (int i = lastIndex; i < source.getPosition(); i++) {
                sb.append(originalTokens.get(i));
            }

            // 2. 处理差异
            if (delta.getType() == DeltaType.DELETE) {
                // 删除的内容：如果是文本，加红；如果是标签，尽量忽略或隐藏，防止破坏布局
                appendDeleted(sb, source.getLines());
            } else if (delta.getType() == DeltaType.INSERT) {
                // 新增的内容：如果是文本，加绿；如果是标签，照常输出
                appendInserted(sb, target.getLines());
            } else if (delta.getType() == DeltaType.CHANGE) {
                // 修改：先删后增
                appendDeleted(sb, source.getLines());
                appendInserted(sb, target.getLines());
            }

            lastIndex = source.getPosition() + source.size();
        }

        // 3. 补全剩余的内容
        for (int i = lastIndex; i < originalTokens.size(); i++) {
            sb.append(originalTokens.get(i));
        }

        return sb.toString();
    }

    /**
     * 处理删除的内容
     */
    private void appendDeleted(StringBuilder sb, List<String> tokens) {
        for (String token : tokens) {
            if (isTag(token)) {
                // 如果删除的是 HTML 标签，我们选择【不输出】或者【输出为空】
                // 这样能避免破坏页面结构（比如删了 </div> 导致页面乱了）
                // 或者是对于图片 <img>，可以给它包个红框
                if (token.startsWith("<img")) {
                    sb.append("<span class='diff-del'>").append(token).append("</span>");
                }
            } else {
                // 普通文本：标红
                sb.append("<span class='diff-del'>").append(token).append("</span>");
            }
        }
    }

    /**
     * 处理新增的内容
     */
    private void appendInserted(StringBuilder sb, List<String> tokens) {
        for (String token : tokens) {
            if (isTag(token)) {
                // 如果是新增的标签（例如新加了一个表格），直接输出，保证新布局生效
                sb.append(token);
            } else {
                // 普通文本：标绿
                sb.append("<span class='diff-add'>").append(token).append("</span>");
            }
        }
    }

    private boolean isTag(String token) {
        return token.startsWith("<") && token.endsWith(">");
    }
}