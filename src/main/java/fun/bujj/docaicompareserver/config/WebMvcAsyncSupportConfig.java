package fun.bujj.docaicompareserver.config;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.servlet.config.annotation.AsyncSupportConfigurer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Spring MVC 异步请求（含 {@code Flux} / SSE 等）使用的线程池。
 *
 * <p>
 * 未配置时框架会使用 {@link org.springframework.core.task.SimpleAsyncTaskExecutor}，
 * 会在日志中提示不适合生产环境；此处改为有界线程池。
 *
 * <p>
 * 标 {@link Primary}：项目中另有 {@code docCompareStreamExecutor}（仅文档比对流式任务使用），
 * {@code @Async} 方法（如论文质检异步任务）需一个默认 {@link org.springframework.core.task.TaskExecutor}，
 * 否则会报 “none is named 'taskExecutor'”。
 */
@Configuration
@RequiredArgsConstructor
public class WebMvcAsyncSupportConfig implements WebMvcConfigurer {

    public static final String MVC_ASYNC_EXECUTOR = "mvcAsyncTaskExecutor";

    @Qualifier(MVC_ASYNC_EXECUTOR)
    private final ThreadPoolTaskExecutor mvcAsyncTaskExecutor;

    @Bean(name = MVC_ASYNC_EXECUTOR)
    @Primary
    public static ThreadPoolTaskExecutor mvcAsyncTaskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(4);
        executor.setMaxPoolSize(32);
        executor.setQueueCapacity(200);
        executor.setThreadNamePrefix("mvc-async-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(60);
        executor.initialize();
        return executor;
    }

    @Override
    public void configureAsyncSupport(AsyncSupportConfigurer configurer) {
        configurer.setTaskExecutor(mvcAsyncTaskExecutor);
        // 流式比对可能较长，避免默认超时过短（可按需调小）
        configurer.setDefaultTimeout(600_000L);
    }
}
