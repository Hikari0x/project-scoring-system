package com.example.scoring;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 项目评分系统后端入口。
 * 双向评分：教师发布项目 → 用户打分 → 计算项目最终成绩 F → 反算用户准确度 u → 排名。
 */
@SpringBootApplication
@EnableScheduling
public class ScoringApplication {

    public static void main(String[] args) {
        SpringApplication.run(ScoringApplication.class, args);
    }
}
