package fun.bujj.docaicompareserver.config;

import io.github.cdimascio.dotenv.Dotenv;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 在 Spring 启动前把仓库根目录的 .env 写入 {@link System#setProperty}，
 * 确保 {@code application.properties} 里 {@code ${SILICONFLOW_API_KEY}} 等占位符能被解析
 *（部分 IDE / Spring AI 绑定时机早于仅靠 {@link DotenvEnvironmentPostProcessor} 注入的 Environment）。
 */
public final class DotenvBootstrap {

    private static final int MAX_PARENT_TRAVERSAL = 12;

    private DotenvBootstrap() {
    }

    /**
     * 从 {@code user.dir} 起向上查找 {@code .env}，将其中键值写入系统属性；
     * 已存在于 OS 环境变量或已有系统属性中的键不会被覆盖。
     */
    public static void loadIntoSystemPropertiesIfAbsent() {
        Path dir = resolveDirectoryContainingEnvFile();
        String directory = dir != null ? dir.toString() : System.getProperty("user.dir", ".");
        Dotenv dotenv = Dotenv.configure()
                .directory(directory)
                .ignoreIfMissing()
                .load();
        dotenv.entries().forEach(e -> {
            String key = e.getKey();
            if (System.getenv(key) != null) {
                return;
            }
            if (System.getProperty(key) != null) {
                return;
            }
            System.setProperty(key, e.getValue());
        });
    }

    /**
     * 自当前工作目录向上查找包含 {@code .env} 的目录（例如工作目录在 {@code target/classes} 时仍能定位到仓库根）。
     */
    public static Path resolveDirectoryContainingEnvFile() {
        Path p = Paths.get(System.getProperty("user.dir", ".")).toAbsolutePath().normalize();
        for (int i = 0; i < MAX_PARENT_TRAVERSAL && p != null; i++) {
            Path env = p.resolve(".env");
            if (Files.isRegularFile(env)) {
                return p;
            }
            p = p.getParent();
        }
        return null;
    }
}
