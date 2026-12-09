package com.example.scoring.service;

import com.example.scoring.common.BusinessException;
import com.example.scoring.domain.Project;
import com.example.scoring.domain.ProjectStatus;
import com.example.scoring.domain.ProjectTemplateItem;
import com.example.scoring.domain.RunStatus;
import com.example.scoring.domain.ScoreTemplate;
import com.example.scoring.domain.ScoreTemplateItem;
import com.example.scoring.domain.User;
import com.example.scoring.domain.repository.ProjectRepository;
import com.example.scoring.domain.repository.ProjectTemplateItemRepository;
import com.example.scoring.domain.repository.ScoreTemplateItemRepository;
import com.example.scoring.domain.repository.ScoreTemplateRepository;
import com.example.scoring.domain.repository.UserRepository;
import com.example.scoring.dto.ImportProjectRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Git 项目导入：clone 到文件系统 data/projects/{id}/workspace，识别技术栈生成启动命令，
 * 从所选评分模板复制维度快照（可微调权重，合计 100%）。
 * 教师调用导入后进入 IMPORTED 等待内部评测；学生提交（v1.22）进入 AWAITING_REVIEW 等待审核。
 * 归属人始终是调用者（教师或学生），删除权限按此判定。
 */
@Service
public class ProjectImportService {

    private static final Logger log = LoggerFactory.getLogger(ProjectImportService.class);

    private final ProjectRepository projectRepository;
    private final UserRepository userRepository;
    private final ScoreTemplateRepository templateRepository;
    private final ScoreTemplateItemRepository templateItemRepository;
    private final ProjectTemplateItemRepository projectTemplateItemRepository;
    private final DockerfileGenerator dockerfileGenerator;

    @Value("${app.run.data-dir:./data/projects}")
    private String dataDir;

    /** v1.27：学生提交即评分，默认评分时长（小时）。 */
    @Value("${app.scoring.default-duration-hours:168}")
    private long defaultDurationHours;

    public ProjectImportService(ProjectRepository projectRepository,
                                UserRepository userRepository,
                                ScoreTemplateRepository templateRepository,
                                ScoreTemplateItemRepository templateItemRepository,
                                ProjectTemplateItemRepository projectTemplateItemRepository,
                                DockerfileGenerator dockerfileGenerator) {
        this.projectRepository = projectRepository;
        this.userRepository = userRepository;
        this.templateRepository = templateRepository;
        this.templateItemRepository = templateItemRepository;
        this.projectTemplateItemRepository = projectTemplateItemRepository;
        this.dockerfileGenerator = dockerfileGenerator;
    }

    @Transactional
    public Project importProject(ImportProjectRequest request, Long userId) {
        return importProject(request, userId, ProjectStatus.IMPORTED);
    }

    /**
     * 学生提交项目（v1.22 归属 / v1.27 提交即评分）：与教师导入同流程，归属人为学生，
     * clone 成功后立即进入 SCORING，截止时间 = now + app.scoring.default-duration-hours。
     * 审核流程从评分主链路解耦（AWAITING_REVIEW/REJECTED 保留为可选质量标记）。
     */
    @Transactional
    public Project submitStudentProject(ImportProjectRequest request, Long studentId) {
        Project p = importProject(request, studentId, ProjectStatus.SCORING);
        p.setScoringDeadline(LocalDateTime.now().plusHours(defaultDurationHours));
        return projectRepository.save(p);
    }

    private Project importProject(ImportProjectRequest request, Long userId, ProjectStatus initialStatus) {
        User owner = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(404, "用户不存在"));
        ScoreTemplate template = templateRepository.findById(request.templateId())
                .orElseThrow(() -> new BusinessException(400, "评分模板不存在"));

        String repoUrl = request.repoUrl().trim();
        // 标题/描述选填：标题留空取仓库地址最后一段；描述留空等 clone 后读 README 首段
        String title = isBlank(request.title()) ? repoNameFromUrl(repoUrl) : request.title().trim();
        String description = isBlank(request.description()) ? null : request.description().trim();

        Project project = new Project();
        project.setTitle(title);
        project.setDescription(description != null ? description : "");
        project.setRepoUrl(repoUrl);
        project.setStatus(initialStatus);
        project.setPublisher(owner);
        project.setTemplate(template);
        project.setRunStatus(RunStatus.NOT_STARTED);
        project.setBuiltin(false);
        project.setCreatedAt(LocalDateTime.now());
        project = projectRepository.save(project);

        Path workspace = Paths.get(dataDir, String.valueOf(project.getId()), "workspace");
        try {
            cloneRepository(repoUrl, workspace);
        } catch (Exception e) {
            projectRepository.delete(project);
            deleteDirectoryTree(workspace.getParent());
            log.warn("导入失败，已回滚项目 {}：{}", project.getId(), e.getMessage());
            throw new BusinessException(400, "Git 仓库克隆失败：" + e.getMessage());
        }

        try {
            // 空仓库（无任何提交）clone 成功但目录无内容：给出明确报错并回滚
            if (isRepoEmpty(workspace)) {
                throw new BusinessException(400, "仓库为空（没有任何提交或文件），请先推送代码到仓库后再导入");
            }

            // 描述未手动填写：尝试读仓库 README 首段文字作为简介
            if (description == null) {
                String readmeSummary = readReadmeSummary(workspace);
                project.setDescription(readmeSummary != null ? readmeSummary : "（暂无简介，可查看仓库 README）");
            }

            project.setSourcePath(workspace.toAbsolutePath().normalize().toString());
            // v1.15：Git 导入项目暂不做本地 Linux 容器/Web IDE——在线运行由远程仓库（cnb 云原生）
            // 承担，本地只负责评分；runCommand 置空使 runnable=false，前端展示"前往远程仓库"跳转。
            // 技术栈识别逻辑保留在 DockerfileGenerator（内置项目构建仍在用），后续如需恢复仅改此处。
            project.setRunCommand(null);
            project.setDemoUrl(isBlank(request.demoUrl()) ? null : request.demoUrl().trim());
            createSnapshot(project, template, request.weights());
            return projectRepository.save(project);
        } catch (BusinessException e) {
            // 识别/校验失败：H2 回滚后自增 id 会被复用，残留目录会让下次 clone 撞目录名，必须清理
            projectRepository.delete(project);
            deleteDirectoryTree(workspace.getParent());
            log.warn("导入失败，已回滚项目 {}：{}", project.getId(), e.getMessage());
            throw e;
        } catch (Exception e) {
            projectRepository.delete(project);
            deleteDirectoryTree(workspace.getParent());
            log.warn("导入失败，已回滚项目 {}：{}", project.getId(), e.getMessage());
            throw new BusinessException(500, "导入失败：" + e.getMessage());
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    /**
     * 从 Git 地址解析仓库名作为标题：取最后一段路径（同时兼容 https://…/repo.git、
     * git@host:group/repo.git、本地路径 …/repo），去掉 .git 后缀；解析不出时要求手动填写。
     */
    String repoNameFromUrl(String repoUrl) {
        String s = repoUrl.trim();
        while (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        int cut = Math.max(s.lastIndexOf('/'), s.lastIndexOf(':'));
        String name = cut >= 0 ? s.substring(cut + 1) : s;
        if (name.endsWith(".git")) {
            name = name.substring(0, name.length() - 4);
        }
        if (name.isBlank()) {
            throw new BusinessException(400, "无法从仓库地址解析项目名，请手动填写项目标题");
        }
        return name.length() > 128 ? name.substring(0, 128) : name;
    }

    /**
     * 读仓库 README 首段文字作为项目简介：跳过标题、徽章、HTML、分隔线等装饰行，
     * 取第一行不少于 4 个字符的正文；无可用内容返回 null。超 512KB 的 README 直接跳过。
     */
    String readReadmeSummary(Path workspace) {
        for (String name : new String[]{"README.md", "readme.md", "README.rst", "README.txt", "README"}) {
            Path f = workspace.resolve(name);
            if (!Files.isRegularFile(f)) {
                continue;
            }
            try {
                if (Files.size(f) > 512 * 1024) {
                    continue;
                }
                for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                    String t = line.trim();
                    if (t.length() < 4) {
                        continue;
                    }
                    char c = t.charAt(0);
                    if (c == '#' || c == '!' || c == '[' || c == '<' || c == '-'
                            || c == '=' || c == '`' || c == '>' || c == '|') {
                        continue; // Markdown 标题/徽章/HTML/分隔线/引用/代码/表格
                    }
                    return t.length() > 200 ? t.substring(0, 200) + "…" : t;
                }
            } catch (IOException ignored) {
                // 编码异常等读不了就跳过该文件
            }
        }
        return null;
    }

    /** git clone --depth 1；失败抛异常。克隆前清理目标目录（H2 回滚后 id 复用可能残留上次失败的目录）。 */
    private void cloneRepository(String repoUrl, Path workspace) throws IOException, InterruptedException {
        deleteDirectoryTree(workspace.getParent());
        Files.createDirectories(workspace.getParent());
        ProcessBuilder pb = new ProcessBuilder("git", "clone", "--depth", "1", repoUrl, workspace.toString());
        pb.redirectErrorStream(true);
        pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        Process p = pb.start();
        boolean done = p.waitFor(180, TimeUnit.SECONDS);
        if (!done) {
            p.destroyForcibly();
            throw new IOException("克隆超时（180s）");
        }
        if (p.exitValue() != 0) {
            throw new IOException("git clone 退出码 " + p.exitValue());
        }
    }

    /** 识别技术栈并生成启动命令（{port} 占位符由运行环境替换）；识别逻辑统一在 DockerfileGenerator。 */
    String detectRunCommand(Path workspace) {
        return dockerfileGenerator.detectRunCommand(workspace);
    }

    /** clone 后的仓库是否没有任何内容（仅 .git 目录或完全为空）。 */    private boolean isRepoEmpty(Path workspace) {
        if (!Files.isDirectory(workspace)) {
            return true;
        }
        try (var stream = Files.list(workspace)) {
            return stream.noneMatch(p -> !p.getFileName().toString().equals(".git"));
        } catch (IOException e) {
            return true;
        }
    }

    /** 递归删除目录树（导入失败回滚时清理工作区；删除失败仅记录日志不影响主流程）。 */
    private void deleteDirectoryTree(Path dir) {
        if (dir == null || !Files.exists(dir)) {
            return;
        }
        try (var stream = Files.walk(dir)) {
            stream.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.delete(p);
                } catch (IOException ignored) {
                    // 清理失败不影响主流程
                }
            });
        } catch (IOException e) {
            log.warn("清理工作区 {} 失败：{}", dir, e.getMessage());
        }
    }

    /** 从模板复制维度快照；weights 非空时应用权重覆盖（校验合计 100%）。 */
    private void createSnapshot(Project project, ScoreTemplate template,
                                List<ImportProjectRequest.WeightOverride> weights) {
        List<ScoreTemplateItem> templateItems = templateItemRepository.findByTemplateId(template.getId());
        if (templateItems.isEmpty()) {
            throw new BusinessException(400, "评分模板未配置维度");
        }

        Map<Long, Integer> overrideMap = new HashMap<>();
        if (weights != null && !weights.isEmpty()) {
            Set<Long> ids = new HashSet<>();
            for (ImportProjectRequest.WeightOverride w : weights) {
                if (!ids.add(w.templateItemId())) {
                    throw new BusinessException(400, "权重配置存在重复维度");
                }
                if (w.weight() == null || w.weight() < 0 || w.weight() > 100) {
                    throw new BusinessException(400, "权重需在 0~100 之间");
                }
                overrideMap.put(w.templateItemId(), w.weight());
            }
            int sum = overrideMap.values().stream().mapToInt(Integer::intValue).sum();
            if (sum != 100) {
                throw new BusinessException(400, "权重合计必须等于 100%（当前 " + sum + "）");
            }
        }

        int defaultSum = templateItems.stream().mapToInt(ScoreTemplateItem::getWeight).sum();
        if (defaultSum != 100) {
            throw new BusinessException(500, "模板「" + template.getName() + "」默认权重合计 " + defaultSum + "，请检查数据");
        }

        List<ProjectTemplateItem> snapshot = new ArrayList<>();
        for (ScoreTemplateItem t : templateItems) {
            ProjectTemplateItem item = new ProjectTemplateItem();
            item.setProject(project);
            item.setDimensionName(t.getDimensionName());
            item.setWeight(overrideMap.getOrDefault(t.getId(), t.getWeight()));
            snapshot.add(item);
        }
        projectTemplateItemRepository.saveAll(snapshot);
    }
}
