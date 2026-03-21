package fun.bujj.docaicompareserver.model.vo;

import fun.bujj.docaicompareserver.model.entity.DocCompareLog;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@Schema(description = "文档对比记录展示对象（文件名使用父类 DocCompareLog 字段，避免与 JOIN 映射重复定义）")
public class DocCompareLogVO extends DocCompareLog {
}