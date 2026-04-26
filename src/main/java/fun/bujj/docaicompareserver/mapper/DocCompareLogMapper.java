package fun.bujj.docaicompareserver.mapper;

import com.github.yulichang.base.MPJBaseMapper; // 引入这个
import fun.bujj.docaicompareserver.model.entity.DocCompareLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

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
}