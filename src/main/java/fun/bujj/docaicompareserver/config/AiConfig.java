package fun.bujj.docaicompareserver.config;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AiConfig {

    @Bean
    public ChatClient chatClient(ChatClient.Builder builder) {
        // 这里可以配置全局的系统提示词 (System Prompt)
        return builder
                .defaultSystem("你是一个专业的文档分析助手，擅长对比分析项目申报书。")
                .build();
    }
}