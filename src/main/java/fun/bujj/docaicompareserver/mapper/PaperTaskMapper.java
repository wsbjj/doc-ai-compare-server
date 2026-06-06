package fun.bujj.docaicompareserver.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import fun.bujj.docaicompareserver.model.entity.PaperTask;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Map;

@Mapper
public interface PaperTaskMapper extends BaseMapper<PaperTask> {

    /**
     * 当前用户文档质检任务概览。平均分从 result_json 中提取 overallScore；
     * 无报告或无分数的任务不参与平均值计算。
     */
    @Select("""
            SELECT
                COUNT(*) as paper_total_count,
                COUNT(CASE WHEN status = 'PROCESSING' OR status = 'PENDING' THEN 1 END) as paper_processing_count,
                COUNT(CASE WHEN status = 'COMPLETED' THEN 1 END) as paper_completed_count,
                COUNT(CASE WHEN status = 'FAILED' THEN 1 END) as paper_failed_count,
                COALESCE(ROUND(AVG(
                    CASE
                        WHEN result_json IS NOT NULL
                         AND result_json <> ''
                         AND result_json ~ '"overallScore"[[:space:]]*:[[:space:]]*[0-9]+(\\.[0-9]+)?'
                        THEN substring(result_json FROM '"overallScore"[[:space:]]*:[[:space:]]*([0-9]+(\\.[0-9]+)?)')::numeric
                        ELSE NULL
                    END
                ), 1), 0) as paper_avg_score
            FROM paper_task
            WHERE create_by = #{createBy}
            """)
    Map<String, Object> selectDashboardStats(@Param("createBy") String createBy);
}
