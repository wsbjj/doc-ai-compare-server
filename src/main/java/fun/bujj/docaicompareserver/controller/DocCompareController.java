package fun.bujj.docaicompareserver.controller;

import fun.bujj.docaicompareserver.common.Result;
import fun.bujj.docaicompareserver.common.security.LoginIdProvider;
import fun.bujj.docaicompareserver.model.dto.StreamEventDTO;
import fun.bujj.docaicompareserver.model.vo.DocCompareResponseVO;
import fun.bujj.docaicompareserver.service.ai.agent.DocCompareService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import reactor.core.publisher.Flux;

import java.io.IOException;

@Slf4j
@RestController
@RequestMapping("/api/doc-compare")
@RequiredArgsConstructor
public class DocCompareController {

    private final DocCompareService docCompareService;
    private final LoginIdProvider loginIdProvider;

    /**
     * 模式 1: 同步文件对比
     * 返回统一的 Result<T> 包装结构
     */
    @PostMapping("/sync")
    public Result<DocCompareResponseVO> compareFilesSync(
            @RequestParam("fileA") MultipartFile fileA,
            @RequestParam("fileB") MultipartFile fileB) {

        // 1. 基础校验
        if (fileA.isEmpty() || fileB.isEmpty()) {
            return Result.error("对比文件不能为空");
        }

        String ownerLoginId = loginIdProvider.currentLoginId().orElse(null);
        if (ownerLoginId == null || ownerLoginId.isBlank()) {
            return Result.unauthorized("请先登录后再进行文档对比");
        }

        long startTimeMs = System.currentTimeMillis();

        try {
            // 2. 【安全处理】将文件流读入内存，防止 Service 异步处理时 InputStream 被意外关闭
            // 使用匿名内部类重写 getFilename，确保 Service 能获取到原始文件名
            ByteArrayResource resourceA = new ByteArrayResource(fileA.getBytes()) {
                @Override
                public String getFilename() {
                    return fileA.getOriginalFilename();
                }
            };
            ByteArrayResource resourceB = new ByteArrayResource(fileB.getBytes()) {
                @Override
                public String getFilename() {
                    return fileB.getOriginalFilename();
                }
            };

            String idA = docCompareService.matchIdOrGenTemp(fileA);
            String idB = docCompareService.matchIdOrGenTemp(fileB);

            // 3. 调用 Service (注意：Service 的参数类型应该是 Resource)
            DocCompareResponseVO response = docCompareService.compare(resourceA, resourceB);

            docCompareService.persistSyncCompareLog(idA, idB, response, resourceA, resourceB, startTimeMs,
                    ownerLoginId);

            // 4. 返回标准 VO
            return Result.success(response);

        } catch (IOException e) {
            log.error("文件读取失败", e);
            return Result.error("文件读取失败: " + e.getMessage());
        } catch (Exception e) {
            log.error("对比服务异常", e);
            return Result.error("对比服务异常: " + e.getMessage());
        }
    }

    /**
     * 模式 2: 流式文件对比 (SSE) - 支持智能 ID 匹配
     * 注意：SSE 接口通常直接返回 Flux，不需要包裹 Result，因为它是持续推送的数据流
     */
    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<Flux<StreamEventDTO>> compareFilesStream(
            @RequestParam("fileA") MultipartFile fileA,
            @RequestParam("fileB") MultipartFile fileB) {

        // 1. 基础校验
        if (fileA.isEmpty() || fileB.isEmpty()) {
            return ResponseEntity.badRequest()
                    .body(Flux.error(new IllegalArgumentException("文件不能为空")));
        }

        log.info("收到流式对比请求: A={}, B={}", fileA.getOriginalFilename(), fileB.getOriginalFilename());

        String ownerLoginId = loginIdProvider.currentLoginId().orElse(null);
        if (ownerLoginId == null || ownerLoginId.isBlank()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Flux.error(new IllegalStateException("请先登录后再进行文档对比")));
        }

        try {
            // 2. 智能匹配 ID (调用 Service 的业务逻辑方法)
            String idA = docCompareService.matchIdOrGenTemp(fileA);
            String idB = docCompareService.matchIdOrGenTemp(fileB);
            log.info("智能匹配ID完成: idA={}, idB={}", idA, idB);

            // 3. 构建 Resource
            ByteArrayResource resourceA = new ByteArrayResource(fileA.getBytes()) {
                @Override
                public String getFilename() {
                    return fileA.getOriginalFilename();
                }
            };
            ByteArrayResource resourceB = new ByteArrayResource(fileB.getBytes()) {
                @Override
                public String getFilename() {
                    return fileB.getOriginalFilename();
                }
            };

            // 4. 调用 Service 的流式对比接口 (传入智能匹配的 ID)
            Flux<StreamEventDTO> eventFlux = docCompareService.compareStream(
                    idA, resourceA,
                    idB, resourceB,
                    ownerLoginId);

            // 5. 返回 SSE 响应 (设置 Headers 防止 Nginx 缓存)
            return ResponseEntity.ok()
                    .header("X-Accel-Buffering", "no")
                    .header("Cache-Control", "no-cache")
                    .header("Connection", "keep-alive")
                    .contentType(MediaType.TEXT_EVENT_STREAM)
                    .body(eventFlux);

        } catch (IOException e) {
            log.error("流式对比初始化失败", e);
            return ResponseEntity.internalServerError().body(Flux.error(new RuntimeException("文件读取失败")));
        } catch (Exception e) {
            log.error("流式对比异常", e);
            return ResponseEntity.internalServerError().body(Flux.error(e));
        }
    }
}