package fun.bujj.docaicompareserver.service.ai.rag;

import fun.bujj.docaicompareserver.common.security.LoginIdProvider;
import fun.bujj.docaicompareserver.config.properties.AppRedisProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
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
 * Key 由 {@link #buildKey(String, int)} 统一生成，可通过 {@code app.redis.*} 增加环境前缀或登录用户维度，避免多租户/多环境共 Redis 时互相覆盖。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ParentDocumentStore {

    private final StringRedisTemplate stringRedisTemplate;
    private final AppRedisProperties appRedisProperties;
    private final LoginIdProvider loginIdProvider;

    /** 逻辑段前缀（在全局 keyPrefix 之后） */
    private static final String PARENT_SEGMENT = "parent_doc:";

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
        try {
            return stringRedisTemplate.opsForValue().get(parentKey);
        } catch (RedisConnectionFailureException e) {
            log.warn("Redis 不可达，跳过父文档加载（搜索仍返回向量命中的子块文本）。key={}, err={}",
                    parentKey, e.getMessage());
            return null;
        } catch (org.springframework.data.redis.RedisSystemException e) {
            Throwable cause = e.getCause();
            if (cause instanceof java.net.ConnectException || (cause != null && cause.getMessage() != null
                    && cause.getMessage().contains("Connection refused"))) {
                log.warn("Redis 连接被拒绝，跳过父文档加载。key={}, err={}", parentKey, e.getMessage());
                return null;
            }
            throw e;
        }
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
     * 构建父文档的 Redis key（与写入 metadata 的 parent_key 必须一致）
     *
     * @param docId       文档 ID
     * @param parentIndex 父文档块索引
     * @return Redis key 字符串
     */
    public long deleteParentChunksByDocId(String docId) {
        if (!StringUtils.hasText(docId)) {
            return 0L;
        }
        String prefix = normalizePrefix(appRedisProperties.getKeyPrefix());
        String normalizedDocId = docId.trim();
        List<String> patterns = List.of(
                prefix + PARENT_SEGMENT + normalizedDocId + ":*",
                prefix + PARENT_SEGMENT + "*:" + normalizedDocId + ":*"
        );
        Set<String> keys = new LinkedHashSet<>();
        for (String pattern : patterns) {
            Set<String> matched = scanKeys(pattern);
            if (matched != null) {
                keys.addAll(matched);
            }
        }
        if (keys.isEmpty()) {
            log.debug("No parent document chunks found for docId={}", normalizedDocId);
            return 0L;
        }
        Long deleted = stringRedisTemplate.delete(keys);
        long count = deleted == null ? 0L : deleted;
        log.debug("Deleted {} parent document chunks for docId={}", count, normalizedDocId);
        return count;
    }

    public String buildKey(String docId, int parentIndex) {
        String prefix = normalizePrefix(appRedisProperties.getKeyPrefix());
        StringBuilder sb = new StringBuilder();
        if (!prefix.isEmpty()) {
            sb.append(prefix);
        }
        sb.append(PARENT_SEGMENT);
        if (appRedisProperties.isParentKeysIncludeLoginId()) {
            String uid = loginIdProvider.currentLoginId().orElse("_anon");
            sb.append(sanitizeKeySegment(uid)).append(':');
        }
        sb.append(docId).append(':').append(parentIndex);
        return sb.toString();
    }

    private static String normalizePrefix(String raw) {
        if (!StringUtils.hasText(raw)) {
            return "";
        }
        String p = raw.trim();
        if (!p.endsWith(":")) {
            p = p + ":";
        }
        return p;
    }

    /** Redis key 中避免冒号、空白等破坏分段语义 */
    private static String sanitizeKeySegment(String s) {
        if (s == null || s.isBlank()) {
            return "_anon";
        }
        return s.replace(':', '_')
                .replace(' ', '_')
                .replace('/', '_')
                .replace('\\', '_');
    }

    private Set<String> scanKeys(String pattern) {
        return stringRedisTemplate.execute((RedisCallback<Set<String>>) connection -> {
            Set<String> keys = new LinkedHashSet<>();
            ScanOptions options = ScanOptions.scanOptions()
                    .match(pattern)
                    .count(1000)
                    .build();
            try (Cursor<byte[]> cursor = connection.keyCommands().scan(options)) {
                while (cursor.hasNext()) {
                    keys.add(new String(cursor.next(), StandardCharsets.UTF_8));
                }
            }
            return keys;
        });
    }
}
