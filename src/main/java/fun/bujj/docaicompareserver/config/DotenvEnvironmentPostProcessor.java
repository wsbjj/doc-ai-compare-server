package fun.bujj.docaicompareserver.config;

import io.github.cdimascio.dotenv.Dotenv;
import io.github.cdimascio.dotenv.DotenvEntry;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.StandardEnvironment;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 在加载 application.properties 之前，从项目运行目录下的 .env 读入键值，
 * 注入到 Environment，从而解析 {@code ${SILICONFLOW_API_KEY}} 等占位符。
 * <p>
 * 工作目录一般为仓库根目录（{@code mvn spring-boot:run}、IDE 默认如此）；
 * 系统环境变量同名时优先于 .env。
 */
public class DotenvEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    static final String SOURCE_NAME = "dotenv";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        MutablePropertySources sources = environment.getPropertySources();
        if (sources.contains(SOURCE_NAME)) {
            return;
        }

        Path envDir = DotenvBootstrap.resolveDirectoryContainingEnvFile();
        String directory = envDir != null ? envDir.toString() : resolveDotenvDirectory();

        Dotenv dotenv = Dotenv.configure()
                .directory(directory)
                .ignoreIfMissing()
                .load();

        Map<String, Object> map = new LinkedHashMap<>();
        for (DotenvEntry entry : dotenv.entries()) {
            map.put(entry.getKey(), entry.getValue());
        }
        if (map.isEmpty()) {
            return;
        }

        sources.addAfter(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                new MapPropertySource(SOURCE_NAME, map));
    }

    private static String resolveDotenvDirectory() {
        String dir = System.getProperty("user.dir");
        return (dir != null && !dir.isBlank()) ? dir : ".";
    }

    /**
     * 早于 {@code ConfigDataEnvironmentPostProcessor}，保证后续配置里的占位符能解析到 .env。
     */
    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 8;
    }
}
