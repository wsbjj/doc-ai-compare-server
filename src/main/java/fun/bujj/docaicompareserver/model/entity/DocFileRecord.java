package fun.bujj.docaicompareserver.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.Builder;
import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 文件记录主表实体
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("doc_file_record")
public class DocFileRecord {

    @TableId(type = IdType.ASSIGN_UUID) // 自动生成 UUID
    private String id;

    private String fileName;

    private String fileType; // 合同、标书等

    private String fileHash; // MD5值，用于去重

    private String storagePath; // 原始文件存储路径

    private Integer chunkCount; // 切片数量

    /**
     * 处理状态：
     * <ul>
     * <li>{@code PROCESSING} — 已上传到 MinIO，正在后台做 OCR + 向量化</li>
     * <li>{@code READY} — 处理完成，可以检索</li>
     * <li>{@code FAILED} — 后台处理失败</li>
     * </ul>
     */
    private String status;

    private LocalDateTime createTime;
}
