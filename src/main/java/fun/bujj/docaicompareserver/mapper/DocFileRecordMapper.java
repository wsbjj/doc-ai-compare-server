package fun.bujj.docaicompareserver.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import fun.bujj.docaicompareserver.model.entity.DocFileRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface DocFileRecordMapper extends BaseMapper<DocFileRecord> {
    /**
     * 根据文件哈希查询文件 ID (只查一个，提升性能)
     */
    @Select("SELECT id FROM doc_file_record WHERE file_hash = #{fileHash} LIMIT 1")
    String selectIdByHash(@Param("fileHash") String fileHash);

    /**
     * 统计本周新增文档数量
     */
    @Select("""
        SELECT COUNT(*) 
        FROM doc_file_record 
        WHERE create_time >= CURRENT_DATE - INTERVAL '7 days'
    """)
    Long selectWeeklyNewCount();
}