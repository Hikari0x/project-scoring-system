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
 * 仅管理员可调用；导入后进入 IMPORTED，等待管理员内部评测。
 */
@Service
public class ProjectImportService {

    private static final Logger log = LoggerFactory.getLogger(ProjectImportService.class);

    private final ProjectRepository projectRepository;
    private final UserRepository userRepository;
    private final ScoreTemplateRepository templateRepository;
    private final ScoreTemplateItemRepository templateItemRepository;
    private final ProjectTemplateItemRepository projectTemplateItemRepository;

    @Value("${app.run.data-dir:./data/projects}")
    private String dataDir;

    public ProjectImportService(ProjectRepository projectRepository,
                                UserRepository userRepository,
                                ScoreTemplateRepository templateRepository,
                                ScoreTemplateItemRepository templateItemRepository,
                                ProjectTemplateItemRepository projectTemplateItemRepository) {
        this.projectRepository = projectRepository;
        this.userRepository = userRepository;
        this.templateRepository = templateRepository;
        this.templateItemRepository = templateItemRepository;
        this.projectTemplateItemRepository = projectTemplateItemRepository;
    }

    @Transactional
    public Project importProject(ImportProjectRequest request, Long adminId) {
        User admin = userRepository.findById(adminId)
                .orElseThrow(() -> new BusinessException(404, "管理员不存在"));
        ScoreTemplate template = templateRepository.findById(request.templateId())
                .orElseThrow(() -> new BusinessException(400, "评分模板不存在"));

        Project project = new Project();
        project.setTitle(request.title().trim());
        project.setDescription(request.description().trim());
        project.setRepoUrl(request.repoUrl().trim());
        project.setStatus(ProjectStatus.IMPORTED);
        project.setPublisher(admin);
        project.setTemplate(template);
        project.setRunStatus(RunStatus.NOT_STARTED);
        project.setBuiltin(false);
        project.setCreatedAt(LocalDateTime.now());
        project = projectRepository.save(project);

        Path workspace = Paths.get(dataDir, String.valueOf(project.getId()), "workspace");
        try {
            cloneRepository(request.repoUrl().trim(), workspace);
        } catch (Exception e) {
            projectRepository.delete(project);
            log.warn("导入失败，已回滚项目 {}：{}", project.getId(), e.getMessage());
            throw new BusinessException(400, "Git 仓库克隆失败：" + e.getMessage());
        }

        project.setSourcePath(workspace.toAbsolutePath().normalize().toString());
        project.setRunCommand(detectRunCommand(workspace));
        createSnapshot(project, template, request.weights());
        return projectRepository.save(project);
    }

    /** git clone --depth 1；失败抛异常。 */
    private void cloneRepository(String repoUrl, Path workspace) throws IOException, InterruptedException {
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

    /** 识别技术栈并生成启动命令（{port} 占位符由沙箱替换）。 */
    String detectRunCommand(Path workspace) {
        boolean packageJson = Files.exists(workspace.resolve("package.json"));
        boolean pom = Files.exists(workspace.resolve("pom.xml"))
                || Files.exists(workspace.resolve("build.gradle"));
        boolean python = Files.exists(workspace.resolve("requirements.txt"))
                || Files.exists(workspace.resolve("app.py"))
                || Files.exists(workspace.resolve("main.py"));
        boolean staticHtml = Files.exists(workspace.resolve("index.html"));

        if (packageJson) {
            return "npm run dev -- --host 0.0.0.0 --port {port}";
        }
        if (pom) {
            return "java -jar $(ls target/*.jar | head -1) --server.port={port}";
        }
        if (python) {
            return "python3 app.py --port {port}";
        }
        if (staticHtml) {
            return "python3 -m http.server {port}";
        }
        throw new BusinessException(400, "无法识别项目技术栈（未发现 package.json/pom.xml/requirements.txt/index.html）");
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
