package fun.bujj.docaicompareserver.service.ai.rag;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * 文档富化器：将 Tika 提取的文本与 OCR 识别的图片文本合并
 *
 * <p>
 * 处理流程（以 PDF 为例）：
 * <ol>
 * <li>用 PDFBox 逐页提取文本</li>
 * <li>对每页判断：文本量 &gt; {@code ocrTextThreshold} 字符 → 只对页内嵌入插图做 OCR；
 * 否则 → 对整页截图做 OCR（纯扫描件）</li>
 * <li>将 OCR 结果以 {@code [图片识别数据: ...]} 形式追加到对应页文字末尾</li>
 * <li>拼接所有页面内容，返回一个完整的富化文本字符串</li>
 * </ol>
 *
 * <p>
 * 对于非 PDF 文件（Word、TXT 等），Tika 已能提取所有文字，
 * 直接返回 Tika 原始文本，不做额外处理。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DocumentEnricher {

    private final OcrService ocrService;

    /** 每页文本长度阈值：超过此值认为 Tika 已提取足够文字，不做全页 OCR（纯图 PDF 一般远低于此值，会走整页视觉识别） */
    @Value("${ocr.text-threshold:500}")
    private int ocrTextThreshold;

    /** PDF 整页渲染 DPI，扫描件/图片型 PDF 用；过高会增大请求体、触发网关限制 */
    @Value("${ocr.page-render-dpi:144}")
    private float pageRenderDpi;

    /** 送 OCR 前将长边缩放到不超过该值（像素），减轻 Vision API 压力 */
    @Value("${ocr.max-image-side-px:1536}")
    private int maxImageSidePx;

    /**
     * 单份 PDF 最多做「整页视觉 OCR」的页数（图片型/扫描页），0 表示不限制。
     * 仅限制整页截图 OCR；文字充足页的「嵌入插图 OCR」不受此项限制。
     */
    @Value("${ocr.max-pdf-pages-to-ocr:0}")
    private int maxPdfPagesToOcr;

    /**
     * 富化 PDF 文档：合并文字层 + 图片 OCR
     *
     * @param pdfBytes PDF 文件字节数组
     * @return 富化后的完整文本（含 {@code [图片识别数据: ...]} 标记）
     */
    public String enrichPdf(byte[] pdfBytes) {
        try (PDDocument document = Loader.loadPDF(pdfBytes)) {
            PDFTextStripper stripper = new PDFTextStripper();
            PDFRenderer renderer = new PDFRenderer(document);
            StringBuilder enrichedText = new StringBuilder();

            int pageCount = document.getNumberOfPages();
            int fullPageOcrRemaining = maxPdfPagesToOcr <= 0 ? Integer.MAX_VALUE : maxPdfPagesToOcr;
            log.info("开始富化 PDF，共 {} 页（图片型页：PDFBox 渲染整页 + 视觉模型 OCR，无需本地 Tesseract；整页 OCR 页数上限={}）",
                    pageCount, maxPdfPagesToOcr <= 0 ? "不限" : maxPdfPagesToOcr);

            for (int pageIndex = 0; pageIndex < pageCount; pageIndex++) {
                // 1. 提取当前页的文字层
                stripper.setStartPage(pageIndex + 1);
                stripper.setEndPage(pageIndex + 1);
                String pageText = stripper.getText(document).strip();
                int textLen = pageText.length();

                enrichedText.append(pageText);

                // 2. 判断是否需要 OCR：文字层薄弱（含纯图片页、扫描件）→ 整页送视觉模型；否则只 OCR 嵌入位图
                boolean lowText = textLen < ocrTextThreshold;

                if (lowText) {
                    if (fullPageOcrRemaining > 0) {
                        log.debug("第 {} 页文字量不足（{}字），执行全页视觉 OCR（图片型/扫描 PDF）", pageIndex + 1, textLen);
                        String fullPageOcr = ocrFullPage(renderer, pageIndex, pageIndex + 1);
                        enrichedText.append(fullPageOcr);
                        if (maxPdfPagesToOcr > 0) {
                            fullPageOcrRemaining--;
                        }
                    } else {
                        log.warn("第 {} 页需全页 OCR 但已达 ocr.max-pdf-pages-to-ocr 上限，跳过本页整页 OCR", pageIndex + 1);
                    }
                } else {
                    log.debug("第 {} 页文字充足（{}字），仅对嵌入插图做 OCR", pageIndex + 1, textLen);
                    List<String> embeddedImageOcrs = ocrEmbeddedImages(document, pageIndex, pageIndex + 1);
                    embeddedImageOcrs.forEach(enrichedText::append);
                }

                enrichedText.append("\n\n");
            }

            return enrichedText.toString().strip();

        } catch (Exception e) {
            log.warn("PDF 富化失败，降级为空字符串: {}", e.getMessage());
            return "";
        }
    }

    /**
     * 对整页截图做 OCR（用于纯扫描件页面）
     */
    private String ocrFullPage(PDFRenderer renderer, int pageIndex, int pageNumber) {
        try {
            BufferedImage pageImage = renderer.renderImageWithDPI(pageIndex, pageRenderDpi, ImageType.RGB);
            pageImage = limitImageSize(pageImage, maxImageSidePx);
            byte[] imageBytes = toBytes(pageImage, "png");
            String hint = "第" + pageNumber + "页扫描件";
            return ocrService.recognizeImage(imageBytes, "image/png", hint);
        } catch (Exception e) {
            log.warn("第 {} 页全页 OCR 失败: {}", pageNumber, e.getMessage());
            return "";
        }
    }

    /**
     * 提取页面内嵌入的图片并逐一做 OCR（用于图文混排页面）
     */
    private List<String> ocrEmbeddedImages(PDDocument document, int pageIndex, int pageNumber) {
        List<String> results = new ArrayList<>();
        try {
            PDPage page = document.getPage(pageIndex);
            // 遍历页面资源中的图片对象
            if (page.getResources() == null)
                return results;

            int imgIndex = 0;
            for (var name : page.getResources().getXObjectNames()) {
                var xObject = page.getResources().getXObject(name);
                if (xObject instanceof PDImageXObject imageXObject) {
                    try {
                        BufferedImage image = imageXObject.getImage();
                        // 过滤掉太小的图片（可能是装饰性图标，无文字）
                        if (image.getWidth() < 50 || image.getHeight() < 50)
                            continue;

                        image = limitImageSize(image, maxImageSidePx);
                        byte[] imageBytes = toBytes(image, "png");
                        imgIndex++;
                        String hint = "第" + pageNumber + "页插图" + imgIndex;
                        String ocrResult = ocrService.recognizeImage(imageBytes, "image/png", hint);
                        if (!ocrResult.isBlank()) {
                            results.add(ocrResult);
                        }
                    } catch (Exception e) {
                        log.warn("第 {} 页第 {} 张插图 OCR 失败: {}", pageNumber, imgIndex + 1, e.getMessage());
                    }
                }
            }
        } catch (Exception e) {
            log.warn("提取第 {} 页嵌入图片失败: {}", pageNumber, e.getMessage());
        }
        return results;
    }

    /**
     * 缩小过长边，避免 Vision 请求体过大或超出模型边长限制
     */
    private static BufferedImage limitImageSize(BufferedImage src, int maxSide) {
        if (src == null || maxSide <= 0) {
            return src;
        }
        int w = src.getWidth();
        int h = src.getHeight();
        int longest = Math.max(w, h);
        if (longest <= maxSide) {
            return src;
        }
        double scale = (double) maxSide / longest;
        int nw = Math.max(1, (int) Math.round(w * scale));
        int nh = Math.max(1, (int) Math.round(h * scale));
        BufferedImage out = new BufferedImage(nw, nh, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(src, 0, 0, nw, nh, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    /**
     * 将 BufferedImage 转换为字节数组
     */
    private byte[] toBytes(BufferedImage image, String format) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(image, format, baos);
        return baos.toByteArray();
    }
}
