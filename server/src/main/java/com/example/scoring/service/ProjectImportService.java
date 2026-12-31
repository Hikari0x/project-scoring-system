package com.example.scoring.service;

import com.example.scoring.common.BusinessException;
import com.example.scoring.domain.Project;
import com.example.scoring.domain.ProjectStatus;
import com.example.scoring.domain.ProjectTemplateItem;
import com.example.scoring.domain.RunStatus;
import com.example.scoring.domain.ScoreTemplate;
import com.example.scoring.domain.ScoreTemplateItem;
import com.example.scoring.domain.Task;
import com.example.scoring.domain.TaskStatus;
import com.example.scoring.domain.User;
import com.example.scoring.domain.UserRole;
import com.example.scoring.domain.repository.ProjectRepository;
import com.example.scoring.domain.repository.ProjectTemplateItemRepository;
import com.example.scoring.domain.repository.ScoreTemplateItemRepository;
import com.example.scoring.domain.repository.TaskRepository;
import com.example.scoring.domain.repository.UserRepository;
import com.example.scoring.dto.SubmitProjectRequest;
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
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 学生按任务提交 Git 项目（v1.32 任务制）：
 * - 提交窗口由所属任务控制：now < submitDeadline 正常提交；截止后仅在任务 allowLate=true
 *   且未到评分截止时间时允许补交（提交物标记 late=true）；
 * - 评分模板由任务决定（学生不可自选模板/权重），维度快照从任务模板复制；
 * - 提交物初始状态跟随任务：任务评分中（迟交）→ SCORING，否则 SUBMITTED（等待统一开评）；
 * - clone 到 data/projects/{id}/workspace，失败回滚项目与目录。
 */
@Service
public class ProjectImportService {

    private static final Logger log = LoggerFactory.getLogger(ProjectImportService.class);

    private final ProjectRepository projectRepository;
    private final UserRepository userRepository;
    private final TaskRepository taskRepository;
    private final TaskService taskService;
    private final ScoreTemplateItemRepository templateItemRepository;
    private final ProjectTemplateItemRepository projectTemplateItemRepository;
    private final DockerfileGenerator dockerfileGenerator;

    @Value("${app.run.data-dir:./data/projects}")
    private String dataDir;

    public ProjectImportService(ProjectRepository projectRepository,
                                UserRepository userRepository,
                                TaskRepository taskRepository,
                                TaskService taskService,
                                ScoreTemplateItemRepository templateItemRepository,
                                ProjectTemplateItemRepository projectTemplateItemRepository,
                                DockerfileGenerator dockerfileGenerator) {
        this.projectRepository = projectRepository;
        this.userRepository = userRepository;
        this.taskRepository = taskRepository;
        this.taskService = taskService;
        this.templateItemRepository = templateItemRepository;
        this.projectTemplateItemRepository = projectTemplateItemRepository;
        this.dockerfileGenerator = dockerfileGenerator;
    }

    /**
     * 学生按任务提交项目：校验任务窗口/提交上限 → clone → 维度快照 → 入库。
     */
    @Transactional
    public Project submitToTask(Long taskId, SubmitProjectRequest request, Long studentId) {
        User owner = userRepository.findById(studentId)
                .orElseThrow(() -> new BusinessException(404, "用户不存在"));
        if (owner.getRole() != UserRole.STUDENT) {
            throw new BusinessException(403, "仅学生可提交任务项目");
        }
        Task task = taskRepository.findById(taskId)
                .orElseThrow(() -> new BusinessException(404, "任务不存在"));
        taskService.advanceIfNeeded(task);
        LocalDateTime now = LocalDateTime.now();

        if (task.getStatus() == TaskStatus.DRAFT) {
            throw new BusinessException(409, "任务尚未发布，暂不能提交");
        }
        boolean late;
        if (now.isBefore(task.getSubmitDeadline())) {
            late = false;
        } else if (task.isAllowLate()
                && (task.getStatus() == TaskStatus.SUBMIT_CLOSED || task.getStatus() == TaskStatus.SCORING)
                && now.isBefore(task.getScoringDeadline())) {
            late = true;
        } else {
            throw new BusinessException(409, "任务提交已截止");
        }

        long mine = projectRepository.countByTaskIdAndPublisherId(taskId, studentId);
        if (mine >= task.getMaxSubmissions()) {
            throw new BusinessException(409,
                    "该任务最多提交 " + task.getMaxSubmissions() + " 个项目，可先删除已有提交再重新提交");
        }

        ScoreTemplate template = task.getTemplate();
        if (template == null) {
            throw new BusinessException(400, "任务未配置评分模板");
        }
        ProjectStatus initialStatus = task.getStatus() == TaskStatus.SCORING
                ? ProjectStatus.SCORING : ProjectStatus.SUBMITTED;

        String repoUrl = request.repoUrl().trim();
        String title = isBlank(request.title()) ? repoNameFromUrl(repoUrl) : request.title().trim();
        String description = isBlank(request.description()) ? null : request.description().trim();

        Project project = new Project();
        project.setTitle(title);
        project.setDescription(description != null ? description : "");
        project.setRepoUrl(repoUrl);
        project.setStatus(initialStatus);
        project.setTask(task);
        project.setPublisher(owner);
        project.setTemplate(template);
        project.setRunStatus(RunStatus.NOT_STARTED);
        project.setBuiltin(false);
        project.setCreatedAt(now);
        project.setSubmittedAt(now);
        project.setLate(late);
        project = projectRepository.save(project);

        Path workspace = Paths.get(dataDir, String.valueOf(project.getId()), "workspace");
        try {
            cloneRepository(repoUrl, workspace);
        } catch (Exception e) {
            projectRepository.delete(project);
            deleteDirectoryTree(workspace.getParent());
            log.warn("提交失败，已回滚项目 {}：{}", project.getId(), e.getMessage());
            throw new BusinessException(400, "Git 仓库克隆失败：" + e.getMessage());
        }

        try {
            if (isRepoEmpty(workspace)) {
                throw new BusinessException(400, "仓库为空（没有任何提交或文件），请先推送代码到仓库后再提交");
            }
            if (description == null) {
                String readmeSummary = readReadmeSummary(workspace);
                project.setDescription(readmeSummary != null ? readmeSummary : "（暂无简介，可查看仓库 README）");
            }
            project.setSourcePath(workspace.toAbsolutePath().normalize().toString());
            // v1.15：Git 提交项目不做本地容器运行，在线运行由远端仓库承担，本地只评分。
            project.setRunCommand(null);
            project.setDemoUrl(isBlank(request.demoUrl()) ? null : request.demoUrl().trim());
            createSnapshot(project, template);
            return projectRepository.save(project);
        } catch (BusinessException e) {
            projectRepository.delete(project);
            deleteDirectoryTree(workspace.getParent());
            log.warn("提交失败，已回滚项目 {}：{}", project.getId(), e.getMessage());
            throw e;
        } catch (Exception e) {
            projectRepository.delete(project);
            deleteDirectoryTree(workspace.getParent());
            log.warn("提交失败，已回滚项目 {}：{}", project.getId(), e.getMessage());
            throw new BusinessException(500, "提交失败：" + e.getMessage());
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

    /** clone 后的仓库是否没有任何内容（仅 .git 目录或完全为空）。 */
    private boolean isRepoEmpty(Path workspace) {
        if (!Files.isDirectory(workspace)) {
            return true;
        }
        try (var stream = Files.list(workspace)) {
            return stream.noneMatch(p -> !p.getFileName().toString().equals(".git"));
        } catch (IOException e) {
            return true;
        }
    }

    /** 递归删除目录树（失败回滚时清理工作区；删除失败仅记录日志不影响主流程）。 */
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

    /** 从任务模板复制维度快照（权重取模板默认值，模板合计必须 100%）。 */
    private void createSnapshot(Project project, ScoreTemplate template) {
        List<ScoreTemplateItem> templateItems = templateItemRepository.findByTemplateId(template.getId());
        if (templateItems.isEmpty()) {
            throw new BusinessException(400, "评分模板未配置维度");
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
            item.setWeight(t.getWeight());
            snapshot.add(item);
        }
        projectTemplateItemRepository.saveAll(snapshot);
    }
}
