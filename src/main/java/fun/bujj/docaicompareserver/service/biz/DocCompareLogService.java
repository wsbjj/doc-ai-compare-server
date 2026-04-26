package fun.bujj.docaicompareserver.service.biz;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.github.yulichang.wrapper.MPJLambdaWrapper; // 必须有这个 import
import fun.bujj.docaicompareserver.mapper.DocCompareLogMapper;
import fun.bujj.docaicompareserver.mapper.DocFileRecordMapper;
import fun.bujj.docaicompareserver.model.dto.DocCompareSaveDTO;
import fun.bujj.docaicompareserver.model.entity.DocCompareLog;
import fun.bujj.docaicompareserver.model.entity.DocFileRecord;
import fun.bujj.docaicompareserver.model.vo.DocCompareLogVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 文档对比记录业务逻辑
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class DocCompareLogService extends ServiceImpl<DocCompareLogMapper, DocCompareLog> {

    private final DocFileRecordMapper docFileRecordMapper;

    /**
     * 获取仪表盘统计数据；对比类指标仅统计 {@code createBy} 对应用户（学号/工号）。
     */
    public Map<String, Object> getDashboardData(String createBy) {
        Map<String, Object> result = new HashMap<>();

        if (!StringUtils.hasText(createBy)) {
            result.put("today_count", 0L);
            result.put("avg_sim", BigDecimal.ZERO);
            result.put("high_risk_count", 0L);
            result.put("yesterday_count", 0L);
            result.put("yesterday_avg_sim", BigDecimal.ZERO);
            result.put("avg_time", 0.0);
            result.put("total_saved_hours", BigDecimal.ZERO);
            result.put("count_change_percent", "0.0");
            result.put("avg_sim_percent", BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP));
            result.put("sim_change_percent", "0.0");
            result.put("avg_time_sec", "0.0");
            Long totalDocs = docFileRecordMapper.selectCount(null);
            Long weeklyNew = docFileRecordMapper.selectWeeklyNewCount();
            result.put("total_docs", totalDocs);
            result.put("weekly_new_docs", weeklyNew);
            return result;
        }

        String owner = createBy.trim();

        // 1. 今日统计
        Map<String, Object> todayStats = baseMapper.selectTodayStats(owner);
        if (todayStats != null) {
            result.putAll(todayStats);
        }

        // 2. 昨日统计（计算环比）
        Map<String, Object> yesterdayStats = baseMapper.selectYesterdayStats(owner);
        if (todayStats != null && yesterdayStats != null) {
            // 今日对比次数环比
            long todayCount = ((Number) todayStats.getOrDefault("today_count", 0)).longValue();
            long yesterdayCount = ((Number) yesterdayStats.getOrDefault("yesterday_count", 0)).longValue();
            if (yesterdayCount > 0) {
                double countChange = ((todayCount - yesterdayCount) * 100.0) / yesterdayCount;
                result.put("count_change_percent", String.format("%.1f", countChange));
            } else {
                result.put("count_change_percent", "0.0");
            }

            // 平均相似度环比
            BigDecimal todaySim = new BigDecimal(todayStats.getOrDefault("avg_sim", 0).toString());
            BigDecimal yesterdaySim = new BigDecimal(yesterdayStats.getOrDefault("yesterday_avg_sim", 0).toString());
            result.put("avg_sim_percent", todaySim.multiply(new BigDecimal(100)).setScale(1, RoundingMode.HALF_UP));

            if (yesterdaySim.compareTo(BigDecimal.ZERO) > 0) {
                BigDecimal simChange = todaySim.subtract(yesterdaySim)
                        .divide(yesterdaySim, 4, RoundingMode.HALF_UP)
                        .multiply(new BigDecimal(100));
                result.put("sim_change_percent", simChange.setScale(1, RoundingMode.HALF_UP).toString());
            } else {
                result.put("sim_change_percent", "0.0");
            }
        }

        // 3. 效能统计
        Map<String, Object> efficiencyStats = baseMapper.selectEfficiencyStats(owner);
        if (efficiencyStats != null) {
            result.putAll(efficiencyStats);

            // 转换平均耗时为秒
            if (efficiencyStats.get("avg_time") != null) {
                double ms = Double.parseDouble(efficiencyStats.get("avg_time").toString());
                result.put("avg_time_sec", String.format("%.1f", ms / 1000.0));
            }
        }

        // 4. 文档总数 + 本周新增
        Long totalDocs = docFileRecordMapper.selectCount(null);
        Long weeklyNew = docFileRecordMapper.selectWeeklyNewCount();
        result.put("total_docs", totalDocs);
        result.put("weekly_new_docs", weeklyNew);

        return result;
    }

    /**
     * 获取最近动态。
     *
     * <p>
     * 文件名优先使用表中快照 {@code base_file_name}/{@code compare_file_name}（流式比对落库时已写入）。
     * 历史数据若快照为空，再按 docId 关联 {@link DocFileRecord} 补全；仍无则给可读占位文案。
     */
    public List<DocCompareLogVO> getRecentActivity(int limit, String createBy) {
        if (!StringUtils.hasText(createBy)) {
            return List.of();
        }
        List<DocCompareLogVO> list = baseMapper.selectJoinList(DocCompareLogVO.class, new MPJLambdaWrapper<DocCompareLog>()
                .selectAll(DocCompareLog.class)
                .eq(DocCompareLog::getCreateBy, createBy.trim())
                .orderByDesc(DocCompareLog::getCreateTime)
                .last("LIMIT " + limit));
        fillMissingDisplayFileNames(list);
        return list;
    }

    /**
     * 按主键查询单条对比记录，且必须属于当前用户（{@code createBy} 与登录学号/工号一致）。
     */
    public DocCompareLogVO getCompareLogDetailForOwner(Long id, String createBy) {
        if (id == null || !StringUtils.hasText(createBy)) {
            return null;
        }
        DocCompareLog row = getOne(new LambdaQueryWrapper<DocCompareLog>()
                .eq(DocCompareLog::getId, id)
                .eq(DocCompareLog::getCreateBy, createBy.trim()));
        if (row == null) {
            return null;
        }
        DocCompareLogVO vo = new DocCompareLogVO();
        BeanUtils.copyProperties(row, vo);
        fillMissingDisplayFileNames(List.of(vo));
        return vo;
    }

    private void fillMissingDisplayFileNames(List<DocCompareLogVO> list) {
        if (list == null || list.isEmpty()) {
            return;
        }
        for (DocCompareLogVO vo : list) {
            if (!StringUtils.hasText(vo.getBaseFileName())) {
                vo.setBaseFileName(lookupFileNameOrPlaceholder(vo.getBaseDocId(), "基准"));
            }
            if (!StringUtils.hasText(vo.getCompareFileName())) {
                vo.setCompareFileName(lookupFileNameOrPlaceholder(vo.getCompareDocId(), "对比"));
            }
        }
    }

    private String lookupFileNameOrPlaceholder(String docId, String roleLabel) {
        if (!StringUtils.hasText(docId)) {
            return "未命名" + roleLabel + "文档";
        }
        if (!docId.startsWith("TEMP_")) {
            DocFileRecord rec = docFileRecordMapper.selectById(docId);
            if (rec != null && StringUtils.hasText(rec.getFileName())) {
                return rec.getFileName();
            }
        }
        if (docId.startsWith("TEMP_")) {
            return roleLabel + "文档(未入库 " + docId + ")";
        }
        return roleLabel + "文档(" + docId.substring(0, Math.min(12, docId.length())) + "…)";
    }

    /**
     * 新增：保存对比结果并计算效能指标
     *
     * @return 已持久化实体（含生成的主键）；失败返回 {@code null}
     */
    public DocCompareLog saveCompareResult(DocCompareSaveDTO dto) {
        DocCompareLog entity = new DocCompareLog();

        // 1. 基础属性复制
        entity.setBaseDocId(dto.getBaseDocId());
        entity.setCompareDocId(dto.getCompareDocId());
        entity.setSimilarity(dto.getSimilarity());
        entity.setRiskLevel(dto.getRiskLevel());
        entity.setResultSummary(dto.getResultSummary());
        entity.setProcessTimeMs(dto.getProcessTimeMs());
        entity.setTokenUsage(dto.getTokenUsage());

        // 1.1 操作人：优先 DTO（流式比对在异步线程中由 Web 层传入学号/工号）
        if (StringUtils.hasText(dto.getCreateBy())) {
            entity.setCreateBy(dto.getCreateBy().trim());
        } else {
            entity.setCreateBy("system");
        }
        if (entity.getCreateTime() == null) {
            entity.setCreateTime(java.time.LocalDateTime.now());
        }

        // 1.2 文件名快照（仪表盘展示）；优先 DTO 上传名，否则按已入库 docId 查库
        entity.setBaseFileName(resolveSnapshotFileName(dto.getBaseDocId(), dto.getBaseFileName()));
        entity.setCompareFileName(resolveSnapshotFileName(dto.getCompareDocId(), dto.getCompareFileName()));

        // 2. 核心算法：自动计算节省工时
        // 公式：(总字数 / 人类阅读速度 500字每分) / 60分钟 = 小时
        if (dto.getTotalWords() != null && dto.getTotalWords() > 0) {
            BigDecimal totalWords = new BigDecimal(dto.getTotalWords());
            BigDecimal humanSpeed = new BigDecimal("500"); // 假设人眼每分钟阅读500字

            // savedHours = totalWords / 500 / 60
            BigDecimal savedHours = totalWords.divide(humanSpeed, 2, RoundingMode.HALF_UP)
                    .divide(new BigDecimal("60"), 1, RoundingMode.HALF_UP);

            entity.setSavedManHours(savedHours);
        } else {
            // 如果没传字数，给个默认值 0.1 小时
            entity.setSavedManHours(new BigDecimal("0.1"));
        }

        // 3. 执行插入
        boolean ok = this.save(entity);
        if (!ok) {
            log.error("保存对比记录失败 baseDocId={} compareDocId={}", dto.getBaseDocId(), dto.getCompareDocId());
            return null;
        }
        return entity;
    }

    /** 写入 MinIO 报告对象键（在 INSERT 之后、上传 PDF 成功后调用） */
    public void updateReportPdfObject(Long id, String objectKey) {
        if (id == null || !StringUtils.hasText(objectKey)) {
            return;
        }
        lambdaUpdate()
                .eq(DocCompareLog::getId, id)
                .set(DocCompareLog::getReportPdfObject, objectKey.trim())
                .update();
    }

    /**
     * 【新增】根据 Hash 查找已存在的文件 ID
     * 用于流式对比时的“自动认亲”
     */
    public String findExistingFileId(String fileHash) {
        String existingId = docFileRecordMapper.selectIdByHash(fileHash);
        if (existingId != null) {
            log.info("🔍 [自动关联] 发现文件已入库: hash={} -> id={}", fileHash, existingId);
        }
        return existingId;
    }

    private String resolveSnapshotFileName(String docId, String uploadHintName) {
        if (StringUtils.hasText(uploadHintName)) {
            return uploadHintName.trim();
        }
        if (!StringUtils.hasText(docId) || docId.startsWith("TEMP_")) {
            return null;
        }
        DocFileRecord rec = docFileRecordMapper.selectById(docId);
        return rec != null && StringUtils.hasText(rec.getFileName()) ? rec.getFileName() : null;
    }
}