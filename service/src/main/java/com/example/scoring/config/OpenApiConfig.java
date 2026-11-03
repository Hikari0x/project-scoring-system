package com.example.scoring.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI 文档元信息。
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI scoringOpenApi() {
        return new OpenAPI().info(new Info()
                .title("项目评分系统 API")
                .version("1.0.0")
                .description("双向评分系统后端：管理员发布项目 → 用户打分 → 计算项目成绩 F → 反算用户准确度 u → 排名。"));
    }
}
