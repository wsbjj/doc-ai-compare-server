package fun.bujj.docaicompareserver.model.vo;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
public class AdminDocumentVO {
    private String id;
    private String fileName;
    private String fileType;
    private String fileHash;
    private String storagePath;
    private Integer chunkCount;
    private String status;
    private LocalDateTime createTime;
    private boolean objectExists;
    private Long objectSize;
    private String previewUrl;
    private String downloadUrl;
}
