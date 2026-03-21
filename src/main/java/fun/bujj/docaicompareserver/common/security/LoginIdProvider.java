package fun.bujj.docaicompareserver.common.security;

import java.util.Optional;

/**
 * 抽象当前请求关联的登录标识，供非 Web 层（如 Redis 键）使用，避免服务类直接依赖 Sa-Token。
 */
public interface LoginIdProvider {

    /**
     * @return 当前登录主键（如学号/工号）；未登录或不可用时为空
     */
    Optional<String> currentLoginId();
}
