package fun.bujj.docaicompareserver.controller;

import fun.bujj.docaicompareserver.model.vo.DocDiffVO;
import fun.bujj.docaicompareserver.model.vo.DocPreviewVO;
import fun.bujj.docaicompareserver.model.vo.Result;
import fun.bujj.docaicompareserver.service.DocDiffService;
import fun.bujj.docaicompareserver.service.DocPreviewService;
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
            String html = docPreviewService.convertDocToHtml(file.getInputStream());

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
        if (nameA != null && !nameA.toLowerCase().endsWith(".doc")) {
            return Result.error("文件A格式错误：当前仅支持 .doc 格式 (Word 97-2003)");
        }
        if (nameB != null && !nameB.toLowerCase().endsWith(".doc")) {
            return Result.error("文件B格式错误：当前仅支持 .doc 格式 (Word 97-2003)");
        }

        try {
            // 调用 Service 生成 Diff HTML
            String resultHtml = docDiffService.compareDocFiles(
                    fileA.getInputStream(),
                    fileB.getInputStream()
            );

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