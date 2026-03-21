package fun.bujj.docaicompareserver.controller;

import fun.bujj.docaicompareserver.common.Result;
import fun.bujj.docaicompareserver.model.dto.StreamEventDTO;
import fun.bujj.docaicompareserver.model.vo.DocCompareResponseVO;
import fun.bujj.docaicompareserver.service.ai.agent.DocAgentOrchestrator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import reactor.core.publisher.Flux;

import java.io.IOException;
import java.util.UUID;

@Slf4j
@RestController
@RequestMapping("/api/doc-compare")
@RequiredArgsConstructor
public class DocCompareAgentController {

    private final DocAgentOrchestrator orchestrator;

    @PostMapping("/agent-sync")
    public Result<DocCompareResponseVO> compareFilesAgentSync(
            @RequestParam("fileA") MultipartFile fileA,
            @RequestParam("fileB") MultipartFile fileB) {
        if (fileA.isEmpty() || fileB.isEmpty()) {
            return Result.error("对比文件不能为空");
        }
        try {
            ByteArrayResource resourceA = new ByteArrayResource(fileA.getBytes()) {
                @Override public String getFilename() { return fileA.getOriginalFilename(); }
            };
            ByteArrayResource resourceB = new ByteArrayResource(fileB.getBytes()) {
                @Override public String getFilename() { return fileB.getOriginalFilename(); }
            };
            DocCompareResponseVO vo = orchestrator.compareViaAgent(resourceA, resourceB);
            return Result.success(vo);
        } catch (IOException e) {
            log.error("Agent 同步比对失败", e);
            return Result.error("文件读取失败: " + e.getMessage());
        } catch (Exception e) {
            log.error("Agent 同步服务异常", e);
            return Result.error("服务异常: " + e.getMessage());
        }
    }

    @PostMapping(value = "/agent-stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<Flux<StreamEventDTO>> compareFilesAgentStream(
            @RequestParam("fileA") MultipartFile fileA,
            @RequestParam("fileB") MultipartFile fileB) {
        if (fileA.isEmpty() || fileB.isEmpty()) {
            return ResponseEntity.badRequest().body(Flux.error(new IllegalArgumentException("对比文件不能为空")));
        }
        try {
            ByteArrayResource resourceA = new ByteArrayResource(fileA.getBytes()) {
                @Override public String getFilename() { return fileA.getOriginalFilename(); }
            };
            ByteArrayResource resourceB = new ByteArrayResource(fileB.getBytes()) {
                @Override public String getFilename() { return fileB.getOriginalFilename(); }
            };
            // 现阶段：直接一次性返回结果，再以流的方式拆分推送详情，兼容前端 SSE 体验
            DocCompareResponseVO vo = orchestrator.compareViaAgent(resourceA, resourceB);

            String traceId = UUID.randomUUID().toString();
            log.info("Agent 流式比对 traceId={}", traceId);
            Flux<StreamEventDTO> flux = Flux.create(sink -> {
                sink.next(StreamEventDTO.of(traceId, "INFO", "Agent 初始化完成，开始比对"));
                sink.next(StreamEventDTO.of(traceId, "SUMMARY", vo.getGlobalVectorSimilarity()));
                if (vo.getDetails() != null) {
                    vo.getDetails().forEach(detail -> sink.next(StreamEventDTO.of(traceId, "DETAIL", detail)));
                }
                sink.next(StreamEventDTO.of(traceId, "DONE", "完成"));
                sink.complete();
            });

            return ResponseEntity.ok()
                    .header("X-Accel-Buffering", "no")
                    .header("Cache-Control", "no-cache")
                    .header("Connection", "keep-alive")
                    .contentType(MediaType.TEXT_EVENT_STREAM)
                    .body(flux);
        } catch (IOException e) {
            log.error("Agent 流式比对初始化失败", e);
            return ResponseEntity.internalServerError().body(Flux.error(new RuntimeException("文件读取失败")));
        } catch (Exception e) {
            log.error("Agent 流式服务异常", e);
            return ResponseEntity.internalServerError().body(Flux.error(new RuntimeException("服务异常")));
        }
    }
}

