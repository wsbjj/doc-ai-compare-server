package fun.bujj.docaicompareserver;

import fun.bujj.docaicompareserver.config.DotenvBootstrap;
import fun.bujj.docaicompareserver.config.properties.AppRedisProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableAsync;

@EnableAsync
@EnableConfigurationProperties(AppRedisProperties.class)
@SpringBootApplication
public class DocAiCompareServerApplication {

    public static void main(String[] args) {
        DotenvBootstrap.loadIntoSystemPropertiesIfAbsent();
        SpringApplication.run(DocAiCompareServerApplication.class, args);
    }

}
