package com.example.scoring.bootstrap;

import com.example.scoring.domain.Project;
import com.example.scoring.domain.ProjectStatus;
import com.example.scoring.domain.ProjectTemplateItem;
import com.example.scoring.domain.RunStatus;
import com.example.scoring.domain.ScoreTemplate;
import com.example.scoring.domain.ScoreTemplateItem;
import com.example.scoring.domain.User;
import com.example.scoring.domain.UserRole;
import com.example.scoring.domain.repository.ProjectRepository;
import com.example.scoring.domain.repository.ProjectTemplateItemRepository;
import com.example.scoring.domain.repository.ScoreTemplateItemRepository;
import com.example.scoring.domain.repository.ScoreTemplateRepository;
import com.example.scoring.domain.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 系统初始化数据（按需写入，互不依赖）：
 * 1. 初始管理员 lht / 123456（users 为空时写入）；普通用户不预置，学生登录页自助注册。
 * 2. 预置 5 套评分模板（score_templates 为空时写入）：通用Web/小程序/桌面/算法/静态站。
 * 3. 内置测试项目：文字版交互式图书管理系统（内置源码位于 sandbox-apps/library-system，
 *    未导入同 repoUrl 项目时写入）：已通过内部评测（reviewScore 隐藏），可直接运行测试。
 */
@Component
public class DataInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);

    public static final String BUILTIN_LIBRARY_REPO_URL = "builtin://library-system";

    private final UserRepository userRepository;
    private final ProjectRepository projectRepository;
    private final ScoreTemplateRepository templateRepository;
    private final ScoreTemplateItemRepository templateItemRepository;
    private final ProjectTemplateItemRepository projectTemplateItemRepository;
    private final PasswordEncoder passwordEncoder;

    public DataInitializer(UserRepository userRepository,
                           ProjectRepository projectRepository,
                           ScoreTemplateRepository templateRepository,
                           ScoreTemplateItemRepository templateItemRepository,
                           ProjectTemplateItemRepository projectTemplateItemRepository,
                           PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.projectRepository = projectRepository;
        this.templateRepository = templateRepository;
        this.templateItemRepository = templateItemRepository;
        this.projectTemplateItemRepository = projectTemplateItemRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(String... args) {
        seedAdmin();
        seedTemplates();
        seedBuiltinLibraryProject();
    }

    private void seedAdmin() {
        if (userRepository.count() > 0) {
            return;
        }
        User admin = new User();
        admin.setUsername("lht");
        admin.setPassword(passwordEncoder.encode("123456"));
        admin.setName("管理员");
        admin.setRole(UserRole.ADMIN);
        admin.setCreatedAt(LocalDateTime.now());
        userRepository.save(admin);
        log.info("初始化初始管理员：lht / 123456");
    }

    private void seedTemplates() {
        if (templateRepository.count() > 0) {
            return;
        }
        Map<String, Map<String, Integer>> templates = new LinkedHashMap<>();
        templates.put("通用Web", Map.of("功能完整性", 30, "界面与交互", 20,
                "代码质量", 20, "文档与可维护性", 15, "创新性", 15));
        templates.put("小程序/移动端", Map.of("功能完整性", 30, "界面与交互", 25,
                "代码质量", 20, "文档", 10, "创新性", 15));
        templates.put("桌面/工具", Map.of("功能完整性", 35, "易用性", 20,
                "代码质量", 25, "文档", 20));
        templates.put("算法/题目", Map.of("正确性", 40, "效率", 25,
                "代码质量", 20, "文档", 15));
        templates.put("静态站", Map.of("内容完整", 30, "设计美观", 30,
                "代码规范", 20, "创新", 20));

        for (Map.Entry<String, Map<String, Integer>> entry : templates.entrySet()) {
            ScoreTemplate t = new ScoreTemplate();
            t.setName(entry.getKey());
            t.setBuiltin(true);
            t = templateRepository.save(t);
            for (Map.Entry<String, Integer> dim : entry.getValue().entrySet()) {
                ScoreTemplateItem item = new ScoreTemplateItem();
                item.setTemplate(t);
                item.setDimensionName(dim.getKey());
                item.setWeight(dim.getValue());
                templateItemRepository.save(item);
            }
        }
        log.info("初始化评分模板 {} 套", templates.size());
    }

    private void seedBuiltinLibraryProject() {
        if (projectRepository.findAll().stream()
                .anyMatch(p -> BUILTIN_LIBRARY_REPO_URL.equals(p.getRepoUrl()))) {
            return;
        }
        User admin = userRepository.findByUsername("lht").orElse(null);
        if (admin == null) {
            return;
        }
        ScoreTemplate template = templateRepository.findByName("通用Web").orElse(null);
        if (template == null) {
            return;
        }

        Project p = new Project();
        p.setTitle("交互式图书管理系统（内置测试项目）");
        p.setDescription("文字版交互式图书管理系统：图书增删改查、分类检索、借阅/归还、预约、逾期提醒、读者管理、统计报表。"
                + "内嵌一次性数据库，沙箱每次启动重置为初始账号（管理员 admin/admin123、读者 reader/123456），"
                + "用于内部测试与外部测试。（v1.0 内置示例项目，无需管理员手动添加）");
        p.setRepoUrl(BUILTIN_LIBRARY_REPO_URL);
        p.setStatus(ProjectStatus.PENDING);
        p.setPublisher(admin);
        p.setTemplate(template);
        p.setReviewScore(92.0);
        p.setReviewNote("内置示例项目，已通过内部评测（评测分仅管理员可见，不计入最终成绩）");
        p.setSourcePath(Paths.get("sandbox-apps/library-system").toAbsolutePath().normalize().toString());
        p.setRunCommand("java -jar target/library-system-1.0.0.jar --server.port={port}");
        p.setRunStatus(RunStatus.NOT_STARTED);
        p.setBuiltin(true);
        p.setCreatedAt(LocalDateTime.now());
        p = projectRepository.save(p);

        for (ScoreTemplateItem t : templateItemRepository.findByTemplateId(template.getId())) {
            ProjectTemplateItem item = new ProjectTemplateItem();
            item.setProject(p);
            item.setDimensionName(t.getDimensionName());
            item.setWeight(t.getWeight());
            projectTemplateItemRepository.save(item);
        }
        log.info("初始化内置测试项目：交互式图书管理系统（源码 {}）", p.getSourcePath());
    }
}
