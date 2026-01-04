package fun.bujj.docaicompareserver.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import fun.bujj.docaicompareserver.model.entity.DocFileRecordEntity;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface DocFileRecordMapper extends BaseMapper<DocFileRecordEntity> {
    // MyBatis-Plus 会自动实现基础增删改查，无需写 XML
}