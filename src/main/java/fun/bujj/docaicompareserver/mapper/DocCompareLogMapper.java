package fun.bujj.docaicompareserver.mapper;

import com.github.yulichang.base.MPJBaseMapper; // 引入这个
import fun.bujj.docaicompareserver.model.entity.DocCompareLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

@Mapper
public interface DocCompareLogMapper extends MPJBaseMapper<DocCompareLog> {
    /**
     * 1. 统计今日数据 (对应仪表盘顶部卡片)
     * 返回: today_count, avg_sim, high_risk_count
     */
    @Select("""
                SELECT
                    COUNT(*) as today_count,
                    COALESCE(AVG(similarity), 0) as avg_sim,
                    COUNT(CASE WHEN risk_level = 'HIGH' THEN 1 END) as high_risk_count
                FROM doc_compare_log
                WHERE DATE(create_time) = CURRENT_DATE
                  AND create_by = #{createBy}
            """)
    Map<String, Object> selectTodayStats(@Param("createBy") String createBy);

    /**
     * 2. 统计全局效能 (对应仪表盘左侧)
     * 返回: avg_time, total_saved_hours
     */
    @Select("""
                SELECT
                    COALESCE(AVG(process_time_ms), 0) as avg_time,
                    COALESCE(SUM(saved_man_hours), 0) as total_saved_hours
                FROM doc_compare_log
                WHERE create_by = #{createBy}
            """)
    Map<String, Object> selectEfficiencyStats(@Param("createBy") String createBy);

    /**
     * 3. 统计昨日数据（用于计算环比）
     * 返回: yesterday_count, yesterday_avg_sim
     */
    @Select("""
                SELECT
                    COUNT(*) as yesterday_count,
                    COALESCE(AVG(similarity), 0) as yesterday_avg_sim
                FROM doc_compare_log
                WHERE DATE(create_time) = CURRENT_DATE - INTERVAL '1 day'
                  AND create_by = #{createBy}
            """)
    Map<String, Object> selectYesterdayStats(@Param("createBy") String createBy);

    /**
     * 4. 统计近 7 日对比量与高风险量。
     */
    @Select("""
                SELECT
                    COUNT(*) as weekly_compare_count,
                    COUNT(CASE WHEN risk_level = 'HIGH' THEN 1 END) as weekly_high_risk_count
                FROM doc_compare_log
                WHERE create_time >= CURRENT_DATE - INTERVAL '6 days'
                  AND create_by = #{createBy}
            """)
    Map<String, Object> selectWeeklyStats(@Param("createBy") String createBy);

    /**
     * 5. 统计当前用户累计对比与已生成报告数量。
     */
    @Select("""
                SELECT
                    COUNT(*) as total_compare_count,
                    COUNT(CASE WHEN report_pdf_object IS NOT NULL AND BTRIM(report_pdf_object) <> '' THEN 1 END) as report_generated_count
                FROM doc_compare_log
                WHERE create_by = #{createBy}
            """)
    Map<String, Object> selectTotalStats(@Param("createBy") String createBy);

    /**
     * 6. 统计当前用户风险等级分布。
     */
    @Select("""
                SELECT
                    COUNT(CASE WHEN risk_level = 'HIGH' THEN 1 END) as "HIGH",
                    COUNT(CASE WHEN risk_level = 'MEDIUM' THEN 1 END) as "MEDIUM",
                    COUNT(CASE WHEN risk_level = 'LOW' THEN 1 END) as "LOW"
                FROM doc_compare_log
                WHERE create_by = #{createBy}
            """)
    Map<String, Object> selectRiskDistribution(@Param("createBy") String createBy);

    /**
     * 7. 近 7 日趋势；无对比日期也返回 0，方便前端绘制稳定条形图。
     */
    @Select("""
                WITH days AS (
                    SELECT generate_series(CURRENT_DATE - INTERVAL '6 days', CURRENT_DATE, INTERVAL '1 day')::date AS day
                )
                SELECT
                    TO_CHAR(days.day, 'YYYY-MM-DD') as date,
                    COUNT(log.id) as count,
                    COALESCE(ROUND(AVG(log.similarity) * 100, 1), 0) as avg_sim_percent,
                    COUNT(CASE WHEN log.risk_level = 'HIGH' THEN 1 END) as high_risk_count
                FROM days
                LEFT JOIN doc_compare_log log
                    ON DATE(log.create_time) = days.day
                   AND log.create_by = #{createBy}
                GROUP BY days.day
                ORDER BY days.day ASC
            """)
    List<Map<String, Object>> selectSevenDayTrend(@Param("createBy") String createBy);
}
