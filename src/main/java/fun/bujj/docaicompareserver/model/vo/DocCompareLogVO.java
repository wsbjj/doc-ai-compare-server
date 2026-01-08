package fun.bujj.docaicompareserver.model.vo;

import fun.bujj.docaicompareserver.model.entity.DocCompareLog;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@Schema(description = "文档对比记录展示对象")
public class DocCompareLogVO extends DocCompareLog {

    @Schema(description = "基准文件名 (A文档)")
    private String baseFileName;

    @Schema(description = "对比文件名 (B文档)")
    private String compareFileName;
}