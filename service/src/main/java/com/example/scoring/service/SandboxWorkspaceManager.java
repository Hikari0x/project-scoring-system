package com.example.scoring.service;

import com.example.scoring.common.BusinessException;
import com.example.scoring.domain.Project;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.TimeUnit;

/**
 * 运行工作目录管理器：定位/克隆项目源码（Docker 容器方案下依赖准备由镜像构建完成，本类不再涉及）。
 *
 * <p>目录解析顺序：
 * <ul>
 *   <li>内置项目：{@code app.run.builtin-dir} 配置优先，否则从工作目录起向上最多 3 层找
 *       {@code sandbox-apps/library-system}（兼容 IDEA 把 service/ 当工作目录、或在仓库根目录启动）；</li>
 *   <li>Git 项目：导入时记录的 {@code sourcePath}，缺失则回落到 {@code app.run.data-dir/{id}/workspace} 并重新 clone。</li>
 * </ul>
 */
@Component
public class SandboxWorkspaceManager {

    private static final Logger log = LoggerFactory.getLogger(SandboxWorkspaceManager.class);

    /** 向上查找的层数上限：service/ → 仓库根 最多 2 层，留一层余量即可，不做无限爬升。 */
    private static final int MAX_UPWARD_LEVELS = 3;

    private static final String BUILTIN_RELATIVE_PATH = "sandbox-apps/library-system";

    @Value("${app.run.data-dir:./data/projects}")
    private String dataDir;

    /** 内置示例项目源码目录（留空则自动查找），可用环境变量 RUN_BUILTIN_DIR 覆盖。 */
    @Value("${app.run.builtin-dir:}")
    private String builtinDir;

    /** 解析项目工作目录；内置项目找不到源码时返回 null，由调用方给出明确提示。 */
    public Path workspaceOf(Project p) {
        if (p.isBuiltin()) {
            // 内置示例项目源码随仓库走，不能依赖库里存的绝对路径（换机器/改目录名即失效）
            return findBuiltinWorkspace();
        }
        if (p.getSourcePath() != null && !p.getSourcePath().isBlank()) {
            return Paths.get(p.getSourcePath());
        }
        return Paths.get(dataDir, String.valueOf(p.getId()), "workspace");
    }

    /** 源码缺失时：内置项目报错；Git 项目重新 clone。 */
    public void ensureSource(Project p, Path workspace) throws IOException, InterruptedException {
        if (Files.isDirectory(workspace) && !isEmptyDirectory(workspace)) {
            return;
        }
        if (p.isBuiltin()) {
            throw new BusinessException(500, "内置项目源码缺失：" + workspace);
        }
        Files.createDirectories(workspace.getParent());
        log.info("工作目录缺失，重新 clone {}", p.getRepoUrl());
        ProcessBuilder pb = new ProcessBuilder("git", "clone", "--depth", "1",
                p.getRepoUrl(), workspace.toString());
        pb.redirectErrorStream(true);
        pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        Process git = pb.start();
        boolean done = git.waitFor(180, TimeUnit.SECONDS);
        if (!done) {
            git.destroyForcibly();
            throw new IOException("git clone 超时");
        }
        if (git.exitValue() != 0) {
            throw new IOException("git clone 退出码 " + git.exitValue());
        }
    }

    // ---------- 内部 ----------

    /** 定位内置示例项目源码；找不到返回 null。 */
    private Path findBuiltinWorkspace() {
        if (builtinDir != null && !builtinDir.isBlank()) {
            Path configured = Paths.get(builtinDir).toAbsolutePath().normalize();
            return Files.isDirectory(configured) ? configured : null;
        }
        Path dir = Paths.get(System.getProperty("user.dir", ".")).toAbsolutePath().normalize();
        for (int i = 0; i < MAX_UPWARD_LEVELS && dir != null; i++, dir = dir.getParent()) {
            Path candidate = dir.resolve(BUILTIN_RELATIVE_PATH);
            if (Files.isDirectory(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    /** 目录是否为空（流式读取完毕即关闭，避免句柄泄漏）。 */
    private boolean isEmptyDirectory(Path dir) throws IOException {
        try (var stream = Files.list(dir)) {
            return stream.findAny().isEmpty();
        }
    }
}
