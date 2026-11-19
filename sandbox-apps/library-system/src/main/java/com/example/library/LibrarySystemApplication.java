package com.example.library;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 内置文字版交互式图书管理系统（v1.0 内置测试项目）。
 * 一次性内嵌 H2 数据库（./data/demo.mv.db），沙箱回收后整目录重置。
 */
@SpringBootApplication
public class LibrarySystemApplication {

    public static void main(String[] args) {
        SpringApplication.run(LibrarySystemApplication.class, args);
    }
}
