package fun.bujj.docaicompareserver.controller;

import fun.bujj.docaicompareserver.model.vo.DocCompareResponse;
import fun.bujj.docaicompareserver.model.dto.StreamEvent;
import fun.bujj.docaicompareserver.service.DocCompareService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import reactor.core.publisher.Flux;


@Slf4j
@RestController
@RequestMapping("/api/doc-compare")
@RequiredArgsConstructor
public class DocCompareController {

    private final DocCompareService docCompareService;

    /**
     * 对比两个上传的文件
     * POST /api/doc-compare/upload
     */
    @PostMapping("/upload")
    public ResponseEntity<DocCompareResponse> compareFiles(
            @RequestParam("fileA") MultipartFile fileA,
            @RequestParam("fileB") MultipartFile fileB) {

        if (fileA.isEmpty() || fileB.isEmpty()) {
            return ResponseEntity.badRequest().build();
        }

        // MultipartFile 可以直接转为 Resource 接口的实现类
        DocCompareResponse response = docCompareService.compare(
                fileA.getResource(),
                fileB.getResource()
        );

        return ResponseEntity.ok(response);
    }

    /**
     * 功能 2: 流式文件对比 (SSE 接口)
     * 核心逻辑：上传文件 -> 转 Resource -> 异步 Flux 推送
     */
    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<Flux<StreamEvent>> compareFilesStream(
            @RequestParam("fileA") MultipartFile fileA,
            @RequestParam("fileB") MultipartFile fileB) {

        // 1. 基础校验
        if (fileA.isEmpty() || fileB.isEmpty()) {
            return ResponseEntity.badRequest()
                    .body(Flux.error(new IllegalArgumentException("对比文件不能为空")));
        }

        log.info("收到流式对比请求: A={}, B={}", fileA.getOriginalFilename(), fileB.getOriginalFilename());

        // 2. 调用 Service 获取流
        // 注意：MultipartFile.getResource() 会返回一个基于内存或临时文件的 InputStreamResource
        // 这一步非常快，真正的耗时逻辑已经在 Service 的 CompletableFuture.runAsync 中异步化了
        Flux<StreamEvent> eventFlux = docCompareService.compareStream(
                fileA.getResource(),
                fileB.getResource()
        );

        // 3. 返回响应，强制设置 Headers 防止 Nginx/浏览器 缓冲
        return ResponseEntity.ok()
                // 【关键】告诉 Nginx/代理服务器不要缓冲数据，立刻发给前端
                .header("X-Accel-Buffering", "no")
                // 禁止浏览器缓存
                .header("Cache-Control", "no-cache")
                // 保持长连接
                .header("Connection", "keep-alive")
                // 指定内容类型为 text/event-stream
                .contentType(MediaType.TEXT_EVENT_STREAM)
                .body(eventFlux);
    }



}