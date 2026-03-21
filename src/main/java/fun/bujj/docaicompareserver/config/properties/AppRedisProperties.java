package fun.bujj.docaicompareserver.config.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 应用层 Redis 键策略：避免多环境/多租户共 Redis 时键碰撞，并可选按登录用户隔离父文档缓存。
 */
@Data
@ConfigurationProperties(prefix = "app.redis")
public class AppRedisProperties {

    /**
     * 全局前缀，例如 prod1: 或 tenantA:。默认空以保持与历史数据兼容（键仍为 parent_doc:...）。
     */
    private String keyPrefix = "";

    /**
     * 为 true 时，父文档 Redis 键会包含当前登录用户标识（未登录用 _anon），防止不同用户在同一 docId 下误读缓存。
     * 启用后需重新建索或接受旧向量 metadata 中的 parent_key 与 Redis 不一致。
     */
    private boolean parentKeysIncludeLoginId = false;
}
