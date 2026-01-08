package fun.bujj.docaicompareserver.controller;

import fun.bujj.docaicompareserver.common.Result; // 假设你有统一返回类
import fun.bujj.docaicompareserver.model.dto.DocCompareSaveDTO;
import fun.bujj.docaicompareserver.model.vo.DocCompareLogVO;
import fun.bujj.docaicompareserver.service.biz.DocCompareLogService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/dashboard")
@Tag(name = "仪表盘数据接口")
@RequiredArgsConstructor
public class DocCompareLogController {

    private final DocCompareLogService docCompareLogService;

    @GetMapping("/stats")
    @Operation(summary = "获取仪表盘核心指标", description = "包含今日对比次数（环比）、平均相似度（环比）、高风险数、知识库文档、效能统计等")
    public Result<Map<String, Object>> getDashboardStats() {
        return Result.success(docCompareLogService.getDashboardData());
    }

    @GetMapping("/recent")
    @Operation(summary = "获取最近对比动态列表", description = "返回最近N条对比记录，包含文件名、相似度、风险等级、时间等")
    public Result<List<DocCompareLogVO>> getRecentActivity(@RequestParam(defaultValue = "6") int limit) {
        return Result.success(docCompareLogService.getRecentActivity(limit));
    }

}
