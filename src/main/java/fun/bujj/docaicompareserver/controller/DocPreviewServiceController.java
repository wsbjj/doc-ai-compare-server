package fun.bujj.docaicompareserver.controller;

import fun.bujj.docaicompareserver.model.dto.HighlightRequest;
import fun.bujj.docaicompareserver.model.vo.DocCompareResponse;
import fun.bujj.docaicompareserver.service.DocDiffService;
import fun.bujj.docaicompareserver.service.DocPreviewService;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

@RestController
@RequestMapping("/api/doc-preview")
@RequiredArgsConstructor
public class DocPreviewServiceController {

    private final DocPreviewService docPreviewService;
    private final DocDiffService docDiffService;

    /**
     * 阶段 1: 纯浏览
     * 上传 .doc 文件，返回未标记的 HTML
     */
    @PostMapping("/raw")
    public ResponseEntity<String> previewRawDoc(@RequestParam("file") MultipartFile file) {
        try {
            String html = docPreviewService.convertDocToHtml(file.getInputStream());
            return ResponseEntity.ok(html);
        } catch (IOException e) {
            return ResponseEntity.internalServerError().body("文件读取失败");
        }
    }

    /**
     * 功能 2: 双文件对比
     * 上传 2 个 .doc 文件，后端进行纯算法 Diff，返回带有红绿高亮的 HTML
     * 优化点：添加 produces 指定返回编码，防止乱码
     */
    @PostMapping(value = "/compare", produces = "text/html;charset=UTF-8")
    public ResponseEntity<String> compareDocs(@RequestParam("fileA") MultipartFile fileA,
                                              @RequestParam("fileB") MultipartFile fileB) {

        if (fileA.isEmpty() || fileB.isEmpty()) {
            return ResponseEntity.badRequest().body("对比文件不能为空");
        }

        // 简单的格式校验 (可选，防止用户传 docx 导致 Service 报错)
        String nameA = fileA.getOriginalFilename();
        String nameB = fileB.getOriginalFilename();
        if (nameA != null && !nameA.toLowerCase().endsWith(".doc")) {
            return ResponseEntity.badRequest().body("文件A格式错误：当前仅支持 .doc 格式 (Word 97-2003)");
        }
        if (nameB != null && !nameB.toLowerCase().endsWith(".doc")) {
            return ResponseEntity.badRequest().body("文件B格式错误：当前仅支持 .doc 格式 (Word 97-2003)");
        }

        try {
            // 调用 DocDiffService 进行纯文本比对并生成 HTML
            String resultHtml = docDiffService.compareDocFiles(
                    fileA.getInputStream(),
                    fileB.getInputStream()
            );
            return ResponseEntity.ok(resultHtml);
        } catch (Exception e) {
            e.printStackTrace();
            // 返回 500 状态码
            return ResponseEntity.internalServerError().body("对比失败: " + e.getMessage());
        }
    }

//    /**
//     * 阶段 2: 渲染高亮
//     * 接收：HTML 字符串 (或重新上传文件) + AI 分析结果
//     * 返回：注入了 class 的 HTML
//     */
//    @PostMapping("/highlight")
//    public ResponseEntity<String> highlightDoc(@RequestBody HighlightRequest request) {
//        try {
//            // 1. 获取原始 HTML (如果请求体里是 html 源码)
//            String html = request.getHtmlContent();
//
//            // 2. 调用 Service 进行高亮注入
//            String markedHtml = docPreviewService.highlightHtml(
//                    html,
//                    request.getSegments(),
//                    request.getType() // 'A' or 'B'
//            );
//
//            return ResponseEntity.ok(markedHtml);
//        } catch (Exception e) {
//            e.printStackTrace();
//            return ResponseEntity.internalServerError().body("高亮渲染失败: " + e.getMessage());
//        }
//    }



}
