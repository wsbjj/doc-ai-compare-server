package fun.bujj.docaicompareserver.service.ai.rag;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 父文档存储（基于 Redis）
 *
 * <p>
 * 父子索引策略：
 * <ul>
 * <li>子文档（小块，约 300 字符）存入 pgvector，用于向量检索定位</li>
 * <li>父文档（大块，约 1200 字符）存入 Redis，用于给 LLM 提供完整上下文</li>
 * <li>子文档 metadata 中的 {@code parent_key} 字段指向对应的父文档 Redis key</li>
 * </ul>
 *
 * <p>
 * Key 格式：{@code parent_doc:{docId}:{parentIndex}}
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ParentDocumentStore {

    private final StringRedisTemplate stringRedisTemplate;

    /** Redis key 前缀 */
    private static final String KEY_PREFIX = "parent_doc:";

    /** 父文档 TTL：30 天 */
    private static final long TTL_DAYS = 30;

    /**
     * 存储一批父文档
     *
     * @param docId        文档 ID
     * @param parentChunks 父文档文本列表（大块）
     */
    public void saveParentChunks(String docId, List<String> parentChunks) {
        for (int i = 0; i < parentChunks.size(); i++) {
            String key = buildKey(docId, i);
            stringRedisTemplate.opsForValue().set(key, parentChunks.get(i), TTL_DAYS, TimeUnit.DAYS);
        }
        log.debug("已存储 {} 个父文档块，docId={}", parentChunks.size(), docId);
    }

    /**
     * 根据 parent_key 读取父文档文本
     *
     * @param parentKey 子文档 metadata 中存储的 parent_key 值
     * @return 父文档文本，如果不存在则返回 null
     */
    public String getParentChunk(String parentKey) {
        if (parentKey == null || parentKey.isBlank())
            return null;
        return stringRedisTemplate.opsForValue().get(parentKey);
    }

    /**
     * 删除某个文档的所有父文档块（用于文档删除时清理）
     *
     * @param docId 文档 ID
     * @param count 父文档块数量
     */
    public void deleteParentChunks(String docId, int count) {
        List<String> keys = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            keys.add(buildKey(docId, i));
        }
        stringRedisTemplate.delete(keys);
        log.debug("已删除 {} 个父文档块，docId={}", count, docId);
    }

    /**
     * 构建父文档的 Redis key
     *
     * @param docId       文档 ID
     * @param parentIndex 父文档块索引
     * @return Redis key 字符串
     */
    public String buildKey(String docId, int parentIndex) {
        return KEY_PREFIX + docId + ":" + parentIndex;
    }
}
