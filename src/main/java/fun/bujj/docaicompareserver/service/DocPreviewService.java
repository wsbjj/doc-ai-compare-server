package fun.bujj.docaicompareserver.service;

import fun.bujj.docaicompareserver.model.vo.DocCompareResponse;
import fun.bujj.docaicompareserver.utils.TextMatcherUtils; // 引入新工具类
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.hwpf.converter.WordToHtmlConverter;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Service;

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

@Slf4j
@Service
public class DocPreviewService {

    /**
     * 将 .doc 文件转换为纯净的 HTML 字符串
     */
    public String convertDocToHtml(InputStream inputStream) {
        try {
            HWPFDocument wordDocument = new HWPFDocument(inputStream);
            org.w3c.dom.Document document = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
            WordToHtmlConverter wordToHtmlConverter = new WordToHtmlConverter(document);
            wordToHtmlConverter.processDocument(wordDocument);
            org.w3c.dom.Document htmlDocument = wordToHtmlConverter.getDocument();
            ByteArrayOutputStream out = new ByteArrayOutputStream();

            // 使用标准接口 Source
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
            throw new RuntimeException("文件解析失败: " + e.getMessage());
        }
    }

//    /**
//     * 核心高亮逻辑：分片匹配
//     */
//    public String highlightHtml(String originalHtml, List<DocCompareResponse.SegmentAnalysis> segments, String type) {
//        if (segments == null || segments.isEmpty()) return originalHtml;
//
//        // 1. 解析 HTML
//        Document doc = Jsoup.parse(originalHtml);
//        Element body = doc.body();
//        if (body == null) return originalHtml;
//
//        // 2. 准备所有的高亮任务 (Tasks)
//        List<TextMatcherUtils.HighlightTask> allTasks = new ArrayList<>();
//
//        for (DocCompareResponse.SegmentAnalysis item : segments) {
//            String targetText = "A".equals(type) ? item.getTextA() : item.getTextB();
//            if (targetText == null || targetText.length() < 2) continue;
//
//            String className = getHighlightClass(item.getRiskLevel());
//            String baseId = "highlight-" + type + "-" + item.getId();
//
//            // === 调用工具类：切分长文本 ===
//            List<String> chunks = TextMatcherUtils.splitToChunks(targetText);
//
//            for (int i = 0; i < chunks.size(); i++) {
//                // 为每个切片创建一个任务，ID 递增
//                allTasks.add(new TextMatcherUtils.HighlightTask(
//                        chunks.get(i),
//                        className,
//                        baseId + "-" + i
//                ));
//            }
//        }
//
//        // 3. 调用工具类：执行批量 DOM 替换
//        TextMatcherUtils.performBatchHighlight(body, allTasks);
//
//        return doc.outerHtml();
//    }
//
//    /**
//     * 根据风险等级获取 Tailwind 样式类 (业务逻辑保留在 Service)
//     */
//    private String getHighlightClass(String riskLevel) {
//        String risk = riskLevel != null ? riskLevel.toUpperCase() : "";
//        if (risk.contains("HIGH") || risk.contains("高")) {
//            return "bg-red-200 text-red-900 border-b-2 border-red-400";
//        } else if (risk.contains("MEDIUM") || risk.contains("中")) {
//            return "bg-orange-200 text-orange-900 border-b-2 border-orange-400";
//        } else if (risk.contains("LOW") || risk.contains("低") || risk.contains("SAFE")) {
//            return "bg-green-200 text-green-900 border-b-2 border-green-400";
//        }
//        return "bg-gray-200";
//    }
}