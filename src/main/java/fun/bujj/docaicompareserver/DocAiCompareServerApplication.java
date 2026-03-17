package fun.bujj.docaicompareserver;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;

@EnableAsync
@SpringBootApplication
public class DocAiCompareServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(DocAiCompareServerApplication.class, args);
    }

}
