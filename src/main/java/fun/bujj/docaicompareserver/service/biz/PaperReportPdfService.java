package fun.bujj.docaicompareserver.service.biz;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import fun.bujj.docaicompareserver.model.dto.PaperQualityReport;
import fun.bujj.docaicompareserver.model.entity.PaperTask;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;

/**
 * 将文档质检任务结果渲染为 PDF（HTML -> PDF）。
 */
@Slf4j
@Service
public class PaperReportPdfService {

    private static final String FONT_FAMILY = "ReportFont";
    private static final String CLASSPATH_FONT_CACHE = "doc-ai-paper-classpath-font.bin";
    private static final Object FONT_LOCK = new Object();
    private static volatile Path cachedClasspathFontPath;

    public byte[] buildPdf(PaperTask task, PaperQualityReport report) throws Exception {
        Objects.requireNonNull(task, "task");
        String html = buildHtml(task, report);

        Path fontPath;
        try {
            fontPath = resolveChineseFontPath();
        } catch (Exception e) {
            log.warn("解析文档质检报告中文字体失败，将尝试无嵌入字体生成 PDF: {}", e.toString());
            fontPath = null;
        }

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.useFastMode();
        if (fontPath != null && Files.isReadable(fontPath)) {
            builder.useFont(fontPath.toFile(), FONT_FAMILY);
        } else {
            log.warn("文档质检报告 PDF 未找到可用中文字体，中文可能显示异常");
        }
        builder.withHtmlContent(html, null);
        builder.toStream(baos);
        builder.run();
        return baos.toByteArray();
    }

    private Path resolveChineseFontPath() throws Exception {
        Path cached = cachedClasspathFontPath;
        if (cached != null && Files.isRegularFile(cached) && Files.size(cached) > 1000L) {
            return cached;
        }
        synchronized (FONT_LOCK) {
            cached = cachedClasspathFontPath;
            if (cached != null && Files.isRegularFile(cached) && Files.size(cached) > 1000L) {
                return cached;
            }
            String[] classpathCandidates = {
                    "fonts/NotoSansSC-Regular.otf",
                    "fonts/NotoSansSC-Regular.ttf",
                    "fonts/NotoSansSC[wght].ttf",
                    "fonts/NotoSansCJKsc-Regular.otf",
                    "fonts/ttf/NotoSansSC/NotoSansSC-Regular.ttf"
            };
            for (String cp : classpathCandidates) {
                ClassPathResource res = new ClassPathResource(cp);
                if (!res.exists()) {
                    continue;
                }
                try (InputStream in = res.getInputStream()) {
                    Path out = Path.of(System.getProperty("java.io.tmpdir"), CLASSPATH_FONT_CACHE);
                    Files.copy(in, out, StandardCopyOption.REPLACE_EXISTING);
                    cachedClasspathFontPath = out;
                    log.info("文档质检报告 PDF 使用中文字体: classpath:{}", cp);
                    return out;
                } catch (Exception ex) {
                    log.debug("读取 classpath 字体失败 {}: {}", cp, ex.getMessage());
                }
            }
        }
        return null;
    }

    private String buildHtml(PaperTask task, PaperQualityReport report) {
        String timeStr = task.getCreateTime() != null
                ? task.getCreateTime().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
                : "-";
        String suggestions = buildSuggestions(report == null ? null : report.getSuggestions());
        String sections = buildSectionIssues(report == null ? null : report.getSectionIssues());

        return """
                <!DOCTYPE html>
                <html><head><meta charset="UTF-8"/>
                <style>
                  body { font-family: %s, sans-serif; font-size: 11px; color: #0f172a; margin: 24px; line-height: 1.55; }
                  h1 { font-size: 20px; margin: 0 0 6px; }
                  h2 { font-size: 14px; margin: 22px 0 10px; color: #1e293b; border-bottom: 1px solid #e2e8f0; padding-bottom: 6px; }
                  .muted { color: #64748b; font-size: 10px; margin: 0 0 16px; }
                  .grid { width: 100%%; border-collapse: collapse; margin-bottom: 16px; }
                  .grid th, .grid td { border: 1px solid #e2e8f0; padding: 7px 9px; text-align: left; vertical-align: top; }
                  .grid th { width: 24%%; background: #f8fafc; color: #475569; }
                  .score { display: inline-block; min-width: 48px; font-weight: 700; color: #4338ca; }
                  .item { border: 1px solid #e2e8f0; border-radius: 8px; padding: 10px 12px; margin-bottom: 10px; page-break-inside: avoid; }
                  .badge { display: inline-block; padding: 2px 7px; border-radius: 6px; font-size: 9px; font-weight: 700; margin-right: 5px; background: #f1f5f9; color: #334155; }
                  .badge-high { background: #fee2e2; color: #b91c1c; }
                  .badge-medium { background: #ffedd5; color: #c2410c; }
                  .label { color: #64748b; font-size: 9px; font-weight: 700; margin: 8px 0 2px; }
                </style></head><body>
                <h1>文档质检报告</h1>
                <p class="muted">任务编号 %s · 生成时间 %s</p>
                <table class="grid">
                  <tr><th>文件名</th><td>%s</td></tr>
                  <tr><th>任务状态</th><td>%s</td></tr>
                  <tr><th>流水线阶段</th><td>%s / %s%%</td></tr>
                  <tr><th>查重结论</th><td>%s</td></tr>
                  <tr><th>综合得分</th><td><span class="score">%s</span></td></tr>
                  <tr><th>查重得分</th><td>%s</td></tr>
                  <tr><th>逻辑得分</th><td>%s</td></tr>
                  <tr><th>规范得分</th><td>%s</td></tr>
                </table>
                <h2>改进建议</h2>
                %s
                <h2>分章节问题</h2>
                %s
                </body></html>
                """.formatted(
                FONT_FAMILY,
                esc(task.getId()),
                esc(timeStr),
                esc(task.getFileName()),
                esc(task.getStatus() == null ? "-" : task.getStatus().name()),
                esc(task.getStage()),
                task.getProgress() == null ? 0 : task.getProgress(),
                esc(report == null ? null : report.getPlagiarismLevel()),
                score(report == null ? null : report.getOverallScore()),
                score(report == null ? null : report.getPlagiarismScore()),
                score(report == null ? null : report.getLogicScore()),
                score(report == null ? null : report.getComplianceScore()),
                suggestions,
                sections);
    }

    private String buildSuggestions(List<PaperQualityReport.ImprovementItem> list) {
        if (list == null || list.isEmpty()) {
            return "<p class=\"muted\">暂无改进建议。</p>";
        }
        StringBuilder sb = new StringBuilder();
        for (PaperQualityReport.ImprovementItem item : list) {
            String problem = firstText(item.getProblem(), item.getDescription(), "未提供问题描述");
            String suggestion = firstText(item.getSuggestion(),
                    item.getProblem() == null ? item.getDescription() : null,
                    "未提供修改建议");
            sb.append("<div class=\"item\">")
                    .append(badge(item.getSeverity()))
                    .append("<span class=\"badge\">").append(esc(item.getDimension())).append("</span>")
                    .append("<div class=\"label\">问题</div><div>").append(esc(problem)).append("</div>")
                    .append("<div class=\"label\">建议</div><div>").append(esc(suggestion)).append("</div>");
            if (item.getDetail() != null && !item.getDetail().isBlank()) {
                sb.append("<div class=\"label\">详细说明</div><div>").append(esc(item.getDetail())).append("</div>");
            }
            sb.append("</div>");
        }
        return sb.toString();
    }

    private String buildSectionIssues(List<PaperQualityReport.SectionIssue> list) {
        if (list == null || list.isEmpty()) {
            return "<p class=\"muted\">暂无分章节问题。</p>";
        }
        StringBuilder sb = new StringBuilder();
        for (PaperQualityReport.SectionIssue item : list) {
            String title = firstText(item.getSection(), "未标注章节")
                    + (item.getParagraphIndex() == null ? "" : " · 第 " + item.getParagraphIndex() + " 段");
            sb.append("<div class=\"item\">")
                    .append("<strong>").append(esc(title)).append("</strong><br/>")
                    .append(badge(item.getSeverity()))
                    .append("<span class=\"badge\">").append(esc(item.getDimension())).append("</span>")
                    .append("<div class=\"label\">问题</div><div>").append(esc(firstText(item.getProblem(), "未提供问题描述"))).append("</div>")
                    .append("<div class=\"label\">建议</div><div>").append(esc(firstText(item.getSuggestion(), "未提供修改建议"))).append("</div>")
                    .append("</div>");
        }
        return sb.toString();
    }

    private String badge(String severity) {
        String value = firstText(severity, "LOW").toUpperCase();
        String cls = "HIGH".equals(value) ? "badge badge-high" : "MEDIUM".equals(value) ? "badge badge-medium" : "badge";
        return "<span class=\"" + cls + "\">" + esc(value) + "</span>";
    }

    private static String score(Double value) {
        return value == null ? "-" : String.format("%.1f", value);
    }

    private static String firstText(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    private static String esc(String s) {
        return HtmlUtils.htmlEscape(s == null ? "" : s, "UTF-8");
    }
}
