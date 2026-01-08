package fun.bujj.docaicompareserver.service.biz;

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
import org.springframework.stereotype.Service;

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
     * 获取仪表盘统计数据 (保持原有逻辑)
     */
    public Map<String, Object> getDashboardData() {
        Map<String, Object> result = new HashMap<>();

        // 1. 今日统计
        Map<String, Object> todayStats = baseMapper.selectTodayStats();
        if (todayStats != null) {
            result.putAll(todayStats);
        }

        // 2. 昨日统计（计算环比）
        Map<String, Object> yesterdayStats = baseMapper.selectYesterdayStats();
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
        Map<String, Object> efficiencyStats = baseMapper.selectEfficiencyStats();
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
     * 获取最近动态 (MyBatis-Plus-Join 实现)
     */
    public List<DocCompareLogVO> getRecentActivity(int limit) {
        // 核心逻辑：这里调用 selectJoinList 需要 Mapper 继承 MPJBaseMapper
        return baseMapper.selectJoinList(DocCompareLogVO.class, new MPJLambdaWrapper<DocCompareLog>()
                .selectAll(DocCompareLog.class) // 查询主表所有字段

                // Join 1: 基准文档 (别名 f1)
                .leftJoin(DocFileRecord.class, "f1", DocFileRecord::getId, DocCompareLog::getBaseDocId)
                .selectAs("f1", DocFileRecord::getFileName, DocCompareLogVO::getBaseFileName)

                // Join 2: 对比文档 (别名 f2)
                .leftJoin(DocFileRecord.class, "f2", DocFileRecord::getId, DocCompareLog::getCompareDocId)
                .selectAs("f2", DocFileRecord::getFileName, DocCompareLogVO::getCompareFileName)

                .orderByDesc(DocCompareLog::getCreateTime)
                .last("LIMIT " + limit));
    }

    /**
     * 新增：保存对比结果并计算效能指标
     */
    public boolean saveCompareResult(DocCompareSaveDTO dto) {
        DocCompareLog entity = new DocCompareLog();

        // 1. 基础属性复制
        entity.setBaseDocId(dto.getBaseDocId());
        entity.setCompareDocId(dto.getCompareDocId());
        entity.setSimilarity(dto.getSimilarity());
        entity.setRiskLevel(dto.getRiskLevel());
        entity.setResultSummary(dto.getResultSummary());
        entity.setProcessTimeMs(dto.getProcessTimeMs());
        entity.setTokenUsage(dto.getTokenUsage());

        // 1.1 补充基础审计字段（防止为空）
        if (entity.getCreateBy() == null) {
            entity.setCreateBy("system");
        }
        if (entity.getCreateTime() == null) {
            entity.setCreateTime(java.time.LocalDateTime.now());
        }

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
        return this.save(entity);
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
}