package fun.bujj.docaicompareserver.model.vo;

import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Builder
public class AdminCompareReportVO {
    private Long id;
    private String baseDocId;
    private String compareDocId;
    private String baseFileName;
    private String compareFileName;
    private BigDecimal similarity;
    private String riskLevel;
    private String resultSummary;
    private Integer processTimeMs;
    private Integer tokenUsage;
    private BigDecimal savedManHours;
    private String createBy;
    private String reportPdfObject;
    private LocalDateTime createTime;
    private boolean hasReport;
    private boolean reportObjectExists;
    private Long reportObjectSize;
    private String reportViewUrl;
    private String reportDownloadUrl;
}
