package fun.bujj.docaicompareserver.controller;

import fun.bujj.docaicompareserver.model.vo.DocDiffVO;
import fun.bujj.docaicompareserver.model.vo.DocPreviewVO;
import fun.bujj.docaicompareserver.common.Result;
import fun.bujj.docaicompareserver.service.biz.DocDiffService;
import fun.bujj.docaicompareserver.service.biz.DocPreviewService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

@RestController
@RequestMapping("/api/doc-preview")
@RequiredArgsConstructor
public class DocPreviewController {

    private final DocPreviewService docPreviewService;
    private final DocDiffService docDiffService;

    /**
     * 阶段 1: 纯浏览
     * 上传 .doc 文件，返回未标记的 HTML
     */
    @PostMapping("/raw")
    public Result<DocPreviewVO> previewRawDoc(@RequestParam("file") MultipartFile file) {
        try {
            String name = file.getOriginalFilename();
            String contentType = file.getContentType();

            // 兜底：有些上传场景可能导致 originalFilename 为 null
            if (name == null && contentType != null) {
                String ct = contentType.toLowerCase();
                if (ct.contains("pdf")) {
                    name = "upload.pdf";
                } else if (ct.contains("openxmlformats-officedocument.wordprocessingml.document")) {
                    name = "upload.docx";
                } else if (ct.contains("word")) {
                    name = "upload.doc";
                }
            }

            if (name != null) {
                String lower = name.toLowerCase();
                if (!lower.endsWith(".doc") && !lower.endsWith(".docx") && !lower.endsWith(".pdf")) {
                    return Result.error("文件格式错误：当前仅支持 .doc / .docx / .pdf");
                }
            }

            String html;
            if (name != null && name.toLowerCase().endsWith(".pdf")) {
                html = docPreviewService.convertPdfToHtml(file.getInputStream());
            } else {
                html = docPreviewService.convertWordToHtml(file.getInputStream(), name);
            }

            // 封装 VO
            DocPreviewVO vo = DocPreviewVO.builder()
                    .htmlContent(html)
                    .build();

            return Result.success(vo);
        } catch (IOException e) {
            return Result.error("文件读取失败: " + e.getMessage());
        }
    }

    /**
     * 功能 2: 双文件对比
     * 上传 2 个 .doc 文件，后端进行纯算法 Diff，返回带有红绿高亮的 HTML
     */
    @PostMapping("/compare")
    public Result<DocDiffVO> compareDocs(@RequestParam("fileA") MultipartFile fileA,
            @RequestParam("fileB") MultipartFile fileB) {

        if (fileA.isEmpty() || fileB.isEmpty()) {
            return Result.error("对比文件不能为空");
        }

        // 简单的格式校验
        String nameA = fileA.getOriginalFilename();
        String nameB = fileB.getOriginalFilename();

        String contentTypeA = fileA.getContentType();
        String contentTypeB = fileB.getContentType();

        // 兜底：有些上传场景可能导致 originalFilename 为 null
        if (nameA == null && contentTypeA != null) {
            String ct = contentTypeA.toLowerCase();
            if (ct.contains("pdf")) {
                nameA = "uploadA.pdf";
            } else if (ct.contains("openxmlformats-officedocument.wordprocessingml.document")) {
                nameA = "uploadA.docx";
            } else if (ct.contains("word")) {
                nameA = "uploadA.doc";
            }
        }
        if (nameB == null && contentTypeB != null) {
            String ct = contentTypeB.toLowerCase();
            if (ct.contains("pdf")) {
                nameB = "uploadB.pdf";
            } else if (ct.contains("openxmlformats-officedocument.wordprocessingml.document")) {
                nameB = "uploadB.docx";
            } else if (ct.contains("word")) {
                nameB = "uploadB.doc";
            }
        }

        if (nameA != null) {
            String lowerA = nameA.toLowerCase();
            if (!lowerA.endsWith(".doc") && !lowerA.endsWith(".docx") && !lowerA.endsWith(".pdf")) {
                return Result.error("文件A格式错误：当前仅支持 .doc / .docx / .pdf");
            }
        }
        if (nameB != null) {
            String lowerB = nameB.toLowerCase();
            if (!lowerB.endsWith(".doc") && !lowerB.endsWith(".docx") && !lowerB.endsWith(".pdf")) {
                return Result.error("文件B格式错误：当前仅支持 .doc / .docx / .pdf");
            }
        }

        try {
            // 调用 Service 生成 Diff HTML
            String resultHtml = docDiffService.compareDocFiles(
                    fileA.getInputStream(),
                    nameA,
                    fileB.getInputStream(),
                    nameB);

            // 封装 VO
            DocDiffVO vo = DocDiffVO.builder()
                    .diffHtml(resultHtml)
                    .build();

            return Result.success(vo);

        } catch (Exception e) {
            e.printStackTrace();
            return Result.error("对比失败: " + e.getMessage());
        }
    }
}