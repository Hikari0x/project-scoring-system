package com.example.scoring.service;

import com.example.scoring.common.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 导入项目"标题/简介自动获取"单测：仓库名解析 + README 首段提取。
 */
class ProjectImportServiceTest {

    // 纯函数测试：仓储依赖用不到，传 null 即可
    private final ProjectImportService service = new ProjectImportService(null, null, null, null, null);

    // ---- repoNameFromUrl：从仓库地址解析项目名 ----

    @Test
    @DisplayName("仓库名解析：https/git ssh/本地路径/尾斜杠 均取最后一段并去 .git")
    void repoNameFromUrl_commonFormats() {
        assertEquals("repo", service.repoNameFromUrl("https://github.com/group/repo.git"));
        assertEquals("project-scoring-system", service.repoNameFromUrl("https://cnb.cool/Hikari0x/project-scoring-system"));
        assertEquals("repo", service.repoNameFromUrl("git@github.com:group/repo.git"));
        assertEquals("repo", service.repoNameFromUrl("/local/path/repo/"));
        assertEquals("library-system", service.repoNameFromUrl("git@cnb.cool:Hikari0x/library-system.git"));
    }

    @Test
    @DisplayName("仓库名解析：解析不出时报 400 要求手动填写标题")
    void repoNameFromUrl_unparseable() {
        assertThrows(BusinessException.class, () -> service.repoNameFromUrl("https://"));
    }

    // ---- readReadmeSummary：README 首段简介提取 ----

    @Test
    @DisplayName("README 提取：跳过标题/徽章/空行，取第一行正文")
    void readmeSummary_skipsDecoration(@TempDir Path dir) throws IOException {
        Files.write(dir.resolve("README.md"), List.of(
                        "# 项目标题",
                        "",
                        "[![CI](https://img.shields.io/badge/ci-passing-green)](x)",
                        "",
                        "这是一个图书管理系统，支持借阅与归还。",
                        "更多细节……"),
                StandardCharsets.UTF_8);
        assertEquals("这是一个图书管理系统，支持借阅与归还。", service.readReadmeSummary(dir));
    }

    @Test
    @DisplayName("README 提取：无 README 或全部是装饰行时返回 null")
    void readmeSummary_missingOrEmpty(@TempDir Path dir) {
        assertNull(service.readReadmeSummary(dir));
    }

    @Test
    @DisplayName("README 提取：超长首行截断到 200 字符")
    void readmeSummary_truncates(@TempDir Path dir) throws IOException {
        String longLine = "简介".repeat(200); // 400 字符
        Files.write(dir.resolve("README.md"), List.of("# T", longLine), StandardCharsets.UTF_8);
        String summary = service.readReadmeSummary(dir);
        assertEquals(201, summary.length()); // 200 字符 + 省略号
    }
}
