package fun.bujj.docaicompareserver.model.vo;

import fun.bujj.docaicompareserver.model.entity.PaperTaskStatus;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
public class AdminPaperReportVO {
    private String taskId;
    private String fileName;
    private String minioUrl;
    private PaperTaskStatus status;
    private String reportPdfObject;
    private String createBy;
    private String stage;
    private Integer progress;
    private LocalDateTime createTime;
    private boolean fileObjectExists;
    private Long fileObjectSize;
    private boolean reportObjectExists;
    private Long reportObjectSize;
    private String fileDownloadUrl;
    private String reportViewUrl;
    private String reportDownloadUrl;
}
