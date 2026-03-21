package fun.bujj.docaicompareserver.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * 文档比对 SSE 后台任务线程池：与全局 ForkJoinPool 隔离，避免多连接互相挤占、也避免在单例里隐式依赖 commonPool。
 */
@Configuration
public class DocCompareStreamExecutorConfig {

    public static final String BEAN_NAME = "docCompareStreamExecutor";

    @Bean(name = BEAN_NAME)
    public Executor docCompareStreamExecutor() {
        ThreadPoolTaskExecutor ex = new ThreadPoolTaskExecutor();
        ex.setCorePoolSize(4);
        ex.setMaxPoolSize(16);
        ex.setQueueCapacity(200);
        ex.setThreadNamePrefix("doc-compare-stream-");
        ex.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        ex.initialize();
        return ex;
    }
}
