package fun.bujj.docaicompareserver.service.biz;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import fun.bujj.docaicompareserver.model.entity.DocCompareLog;
import fun.bujj.docaicompareserver.model.vo.DocCompareResponseVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;

/**
 * 将对比记录与片段明细渲染为 PDF（HTML → PDF，需 classpath 或依赖内嵌中文字体；不从网络下载）。
 */
@Slf4j
@Service
public class CompareReportPdfService {

    private static final String FONT_FAMILY = "ReportFont";
    private static final String CLASSPATH_FONT_CACHE = "doc-ai-compare-classpath-font.bin";
    private static final Object FONT_LOCK = new Object();
    private static volatile Path cachedClasspathFontPath;

    /**
     * 字体缺失时打印的排查说明（多行，便于运维复制检索）。
     */
    private static final String[] FONT_MISSING_HINT_LINES = {
            "[对比报告 PDF] 未找到可用的中文字体文件，已尝试无嵌入字体生成 PDF；中文可能显示为方框或乱码。",
            "请按下列顺序自检：",
            "(1) 将 Noto Sans SC 静态字体放到模块目录：src/main/resources/fonts/",
            "    文件名必须与下列之一完全一致（区分大小写）：NotoSansSC-Regular.ttf | NotoSansSC-Regular.otf | NotoSansCJKsc-Regular.otf",
            "    不要使用 Google 仓库里的可变字体默认名 NotoSansSC[wght].ttf 作为主文件名；若只有该文件，请改名为 NotoSansSC-Regular.ttf 或保留本仓库已支持的 fonts/NotoSansSC[wght].ttf 候选。",
            "(2) 或确认 pom 依赖 com.helger.font:ph-fonts-noto-sans-sc 已打入 fat jar，且存在资源路径 fonts/ttf/NotoSansSC/NotoSansSC-Regular.ttf（依赖内置）。",
            "(3) 重新 mvn package 后部署；仅把文件放在源码目录而未重新打包时，线上 jar 仍无字体。",
            "(4) 若仍失败，开启 debug 日志：logging.level.fun.bujj.docaicompareserver.service.biz.CompareReportPdfService=debug，查看具体哪条 classpath 读取失败。"
    };

    /**
     * @param globalVectorSimilarityPercent 宏观向量相似度 0–100
     * @param totalSimilarSegments           参与比对的相似片段组数
     */
    public byte[] buildPdf(DocCompareLog docLog,
            List<DocCompareResponseVO.SegmentAnalysis> segments,
            double globalVectorSimilarityPercent,
            int totalSimilarSegments) throws Exception {
        Objects.requireNonNull(docLog, "docLog");
        String html = buildHtml(docLog, segments == null ? List.of() : segments,
                globalVectorSimilarityPercent, totalSimilarSegments);

        Path fontPath;
        try {
            fontPath = resolveChineseFontPath();
        } catch (Exception e) {
            log.warn("解析中文字体路径失败，将尝试无嵌入字体生成 PDF: {}", e.toString());
            fontPath = null;
        }
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.useFastMode();
        if (fontPath != null && Files.isReadable(fontPath)) {
            builder.useFont(fontPath.toFile(), FONT_FAMILY);
        } else {
            for (String line : FONT_MISSING_HINT_LINES) {
                log.warn(line);
            }
        }
        builder.withHtmlContent(html, null);
        builder.toStream(baos);
        builder.run();
        return baos.toByteArray();
    }

    /**
     * 仅从 classpath / 依赖 jar 解析字体，复制到临时文件供 openhtmltopdf 使用；无网络下载。
     */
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
            // 顺序：本模块 resources → Maven 依赖 ph-fonts-noto-sans-sc 内置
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
                    log.info("对比报告 PDF 使用中文字体: classpath:{}", cp);
                    return out;
                } catch (Exception ex) {
                    log.debug("读取 classpath 字体失败 {}: {}", cp, ex.getMessage());
                }
            }
        }
        return null;
    }

    private String buildHtml(DocCompareLog docLog,
            List<DocCompareResponseVO.SegmentAnalysis> segments,
            double globalVectorSimilarityPercent,
            int totalSimilarSegments) {
        String timeStr = docLog.getCreateTime() != null
                ? docLog.getCreateTime().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
                : "—";
        String sim = docLog.getSimilarity() != null
                ? docLog.getSimilarity().setScale(4, RoundingMode.HALF_UP).toPlainString()
                : "—";
        String simPct = docLog.getSimilarity() != null
                ? docLog.getSimilarity().multiply(java.math.BigDecimal.valueOf(100))
                        .setScale(2, RoundingMode.HALF_UP).toPlainString()
                : "—";

        StringBuilder segRows = new StringBuilder();
        int n = 1;
        for (DocCompareResponseVO.SegmentAnalysis s : segments) {
            segRows.append("<tr>")
                    .append("<td>").append(n++).append("</td>")
                    .append("<td>").append(esc(s.getTextA())).append("</td>")
                    .append("<td>").append(esc(s.getTextB())).append("</td>")
                    .append("<td>").append(String.format("%.2f", s.getVectorScore())).append("</td>")
                    .append("<td>").append(s.getAiScore()).append("</td>")
                    .append("<td>").append(esc(s.getAnalysis())).append("</td>")
                    .append("<td>").append(esc(s.getConclusion())).append("</td>")
                    .append("</tr>\n");
        }
        if (segments.isEmpty()) {
            segRows.append(
                    "<tr><td colspan=\"7\" style=\"text-align:center;color:#64748b\">无相似片段或未进行逐段 AI 分析</td></tr>");
        }

        return """
                <!DOCTYPE html>
                <html><head><meta charset="UTF-8"/>
                <style>
                  body { font-family: %s, sans-serif; font-size: 11px; color: #0f172a; margin: 24px; }
                  h1 { font-size: 18px; margin: 0 0 8px; }
                  .muted { color: #64748b; font-size: 10px; margin-bottom: 16px; }
                  table.meta { width: 100%%; border-collapse: collapse; margin-bottom: 20px; }
                  table.meta th, table.meta td { border: 1px solid #e2e8f0; padding: 6px 8px; text-align: left; vertical-align: top; }
                  table.meta th { width: 28%%; background: #f8fafc; color: #475569; }
                  h2 { font-size: 13px; margin: 20px 0 8px; color: #334155; }
                  table.seg { width: 100%%; border-collapse: collapse; font-size: 9px; }
                  table.seg th, table.seg td { border: 1px solid #e2e8f0; padding: 5px 6px; vertical-align: top; word-wrap: break-word; }
                  table.seg th { background: #f1f5f9; }
                </style></head><body>
                <h1>文档智能对比报告</h1>
                <p class="muted">记录编号 #%s · 对比时间 %s</p>
                <table class="meta">
                  <tr><th>基准文件</th><td>%s</td></tr>
                  <tr><th>对比文件</th><td>%s</td></tr>
                  <tr><th>宏观向量相似度</th><td>%s %%（相似片段组数：%d）</td></tr>
                  <tr><th>综合相似度（0–1）</th><td>%s（约 %s %%）</td></tr>
                  <tr><th>风险等级</th><td>%s</td></tr>
                  <tr><th>分析摘要</th><td>%s</td></tr>
                  <tr><th>处理耗时</th><td>%s ms</td></tr>
                  <tr><th>估算 Token</th><td>%s</td></tr>
                </table>
                <h2>逐段分析</h2>
                <table class="seg">
                  <thead><tr>
                    <th>#</th><th>片段 A</th><th>片段 B</th><th>向量分</th><th>AI 分</th><th>分析</th><th>结论</th>
                  </tr></thead>
                  <tbody>%s</tbody>
                </table>
                </body></html>
                """.formatted(
                FONT_FAMILY,
                docLog.getId() != null ? docLog.getId() : 0L,
                esc(timeStr),
                esc(nvl(docLog.getBaseFileName())),
                esc(nvl(docLog.getCompareFileName())),
                String.format("%.2f", globalVectorSimilarityPercent),
                totalSimilarSegments,
                esc(sim),
                esc(simPct),
                esc(nvl(docLog.getRiskLevel())),
                esc(nvl(docLog.getResultSummary())),
                docLog.getProcessTimeMs() != null ? docLog.getProcessTimeMs() : 0,
                docLog.getTokenUsage() != null ? docLog.getTokenUsage() : 0,
                segRows.toString());
    }

    private static String nvl(String s) {
        return s != null ? s : "";
    }

    private static String esc(String s) {
        return HtmlUtils.htmlEscape(nvl(s), "UTF-8");
    }
}
