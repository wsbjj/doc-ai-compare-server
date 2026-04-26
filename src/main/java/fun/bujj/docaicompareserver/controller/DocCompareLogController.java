package fun.bujj.docaicompareserver.controller;

import fun.bujj.docaicompareserver.common.Result;
import fun.bujj.docaicompareserver.common.security.LoginIdProvider;
import fun.bujj.docaicompareserver.model.vo.DocCompareLogVO;
import fun.bujj.docaicompareserver.service.MinioService;
import fun.bujj.docaicompareserver.service.biz.DocCompareLogService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.HashMap;

@RestController
@RequestMapping("/api/dashboard")
@Tag(name = "仪表盘数据接口")
@RequiredArgsConstructor
public class DocCompareLogController {

    private final DocCompareLogService docCompareLogService;
    private final LoginIdProvider loginIdProvider;
    private final MinioService minioService;

    @GetMapping("/stats")
    @Operation(summary = "获取仪表盘核心指标", description = "包含今日对比次数（环比）、平均相似度（环比）、高风险数、知识库文档、效能统计等")
    public Result<Map<String, Object>> getDashboardStats() {
        String loginId = loginIdProvider.currentLoginId().orElse(null);
        return Result.success(docCompareLogService.getDashboardData(loginId));
    }

    @GetMapping("/recent")
    @Operation(summary = "获取最近对比动态列表", description = "返回最近N条对比记录，包含文件名、相似度、风险等级、时间等")
    public Result<List<DocCompareLogVO>> getRecentActivity(@RequestParam(defaultValue = "6") int limit) {
        String loginId = loginIdProvider.currentLoginId().orElse(null);
        return Result.success(docCompareLogService.getRecentActivity(limit, loginId));
    }

    @GetMapping("/compare-log/{id}")
    @Operation(summary = "获取单条对比记录详情", description = "用于下载记录等；仅返回当前登录用户本人的记录")
    public Result<DocCompareLogVO> getCompareLogDetail(@PathVariable Long id) {
        String loginId = loginIdProvider.currentLoginId().orElse(null);
        if (!StringUtils.hasText(loginId)) {
            return Result.unauthorized("请先登录");
        }
        DocCompareLogVO vo = docCompareLogService.getCompareLogDetailForOwner(id, loginId);
        if (vo == null) {
            return Result.error("记录不存在或无权查看");
        }
        return Result.success(vo);
    }

    @GetMapping("/compare-log/{id}/report-pdf")
    @Operation(summary = "获取对比报告 PDF 预签名下载地址", description = "仅本人记录；无报告时返回错误")
    public Result<Map<String, String>> getCompareReportPdfUrl(@PathVariable Long id) {
        String loginId = loginIdProvider.currentLoginId().orElse(null);
        if (!StringUtils.hasText(loginId)) {
            return Result.unauthorized("请先登录");
        }
        DocCompareLogVO vo = docCompareLogService.getCompareLogDetailForOwner(id, loginId);
        if (vo == null) {
            return Result.error("记录不存在或无权查看");
        }
        if (!StringUtils.hasText(vo.getReportPdfObject())) {
            return Result.error("该记录暂无已生成的 PDF 报告");
        }
        try {
            String downloadUrl = minioService.getPresignedUrl(vo.getReportPdfObject().trim());
            Map<String, String> data = new HashMap<>(2);
            data.put("downloadUrl", downloadUrl);
            return Result.success(data);
        } catch (Exception e) {
            return Result.error("生成下载链接失败: " + e.getMessage());
        }
    }

}
