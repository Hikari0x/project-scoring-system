package com.example.scoring.bootstrap;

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
import com.example.scoring.domain.repository.ScoreTemplateRepository;
import com.example.scoring.domain.repository.TaskRepository;
import com.example.scoring.domain.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 系统初始化数据（按需写入，互不依赖）：
 * 1. 初始教师 lht / 123456（users 为空时写入）；学生不预置，学生登录页自助注册。
 * 2. 预置 5 套评分模板（score_templates 为空时写入）：通用Web/小程序/桌面/算法/静态站。
 * 3. 内置体验任务 + 内置测试项目：文字版交互式图书管理系统（内置源码位于 sandbox-apps/library-system）
 *    挂在任务「内置体验任务（图书管理系统）」下并直接处于评分中，可直接运行/打分。
 * 4. 演示数据（app.seed.demo=true 时写入）：
 *    3 位体验教师 teacher01~teacher03（TEACHER）+ 3 位体验学生 student01~student03（STUDENT），
 *    密码均 123456；历史 demo01~demo10 不再新增（旧库保留）。
 */
@Component
public class DataInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);

    public static final String BUILTIN_LIBRARY_REPO_URL = "builtin://library-system";
    public static final String BUILTIN_TASK_TITLE = "内置体验任务（图书管理系统）";

    /** 演示数据开关（默认开启；E2E 与集成测试通过 --app.seed.demo=false 关闭）。 */
    @Value("${app.seed.demo:true}")
    private boolean demoSeedEnabled;

    private final UserRepository userRepository;
    private final ProjectRepository projectRepository;
    private final TaskRepository taskRepository;
    private final ScoreTemplateRepository templateRepository;
    private final ScoreTemplateItemRepository templateItemRepository;
    private final ProjectTemplateItemRepository projectTemplateItemRepository;
    private final PasswordEncoder passwordEncoder;
    private final JdbcTemplate jdbcTemplate;

    public DataInitializer(UserRepository userRepository,
                           ProjectRepository projectRepository,
                           TaskRepository taskRepository,
                           ScoreTemplateRepository templateRepository,
                           ScoreTemplateItemRepository templateItemRepository,
                           ProjectTemplateItemRepository projectTemplateItemRepository,
                           PasswordEncoder passwordEncoder,
                           JdbcTemplate jdbcTemplate) {
        this.userRepository = userRepository;
        this.projectRepository = projectRepository;
        this.taskRepository = taskRepository;
        this.templateRepository = templateRepository;
        this.templateItemRepository = templateItemRepository;
        this.projectTemplateItemRepository = projectTemplateItemRepository;
        this.passwordEncoder = passwordEncoder;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional
    public void run(String... args) {
        migrateLegacyRoles();
        migrateLegacyProjectStatus();
        seedAdmin();
        seedTemplates();
        seedBuiltinLibraryProject();
        seedDemoData();
    }

    /**
     * 角色口径迁移：历史库中的 ADMIN/USER 统一改为 TEACHER/STUDENT（教师 / 学生）。
     * 必须在任何用户读取之前执行，否则 JPA 按枚举名反序列化旧值会失败。
     */
    private void migrateLegacyRoles() {
        try {
            relaxRoleColumn();
            applyLegacyRoleUpdates();
        } catch (Exception e) {
            log.warn("角色口径迁移跳过：{}", e.getMessage());
        }
    }

    /**
     * 把 users.role 从 H2 原生 ENUM('ADMIN','USER') 放宽为 VARCHAR(16)。
     * H2 的 ENUM 列按取值集合做写入校验，直接 update 成 'TEACHER' 会被拒绝；
     * 放宽为字符串后即可迁移旧值，且 JPA（EnumType.STRING）读写完全兼容。已是 VARCHAR 时忽略异常。
     */
    private void relaxRoleColumn() {
        try {
            jdbcTemplate.execute("alter table users alter column role set data type varchar(16)");
        } catch (Exception e) {
            // 建库早期表还不存在，或列已是 VARCHAR：都无需处理
        }
    }

    private void applyLegacyRoleUpdates() {
        int teachers = jdbcTemplate.update("update users set role=? where role=?", "TEACHER", "ADMIN");
        int students = jdbcTemplate.update("update users set role=? where role=?", "STUDENT", "USER");
        if (teachers + students > 0) {
            log.info("角色口径迁移完成：ADMIN→TEACHER {} 条，USER→STUDENT {} 条", teachers, students);
        }
        // 展示名同步：历史库里的"演示用户NN""管理员"改为"演示学生NN""教师"
        int renamed = jdbcTemplate.update("update users set name = replace(name, ?, ?) where name like ?",
                "演示用户", "演示学生", "演示用户%");
        renamed += jdbcTemplate.update("update users set name=? where username=? and name=?",
                "教师", "lht", "管理员");
        if (renamed > 0) {
            log.info("展示名同步完成：{} 条", renamed);
        }
    }

    private void seedAdmin() {
        if (userRepository.count() > 0) {
            return;
        }
        User admin = new User();
        admin.setUsername("lht");
        admin.setPassword(passwordEncoder.encode("123456"));
        admin.setName("教师");
        admin.setRole(UserRole.TEACHER);
        admin.setCreatedAt(LocalDateTime.now());
        userRepository.save(admin);
        log.info("初始化初始教师：lht / 123456");
    }

    private void seedTemplates() {
        if (templateRepository.count() > 0) {
            return;
        }
        Map<String, Map<String, Integer>> templates = new LinkedHashMap<>();
        // 注意：维度顺序即打分表单展示顺序，必须用 LinkedHashMap 保持“功能/界面/代码/文档/创新”等文档顺序，
        // 不能用 Map.of（哈希序随机，会打乱表单维度排列）
        templates.put("通用Web", orderedMap("功能完整性", 30, "界面与交互", 20,
                "代码质量", 20, "文档与可维护性", 15, "创新性", 15));
        templates.put("小程序/移动端", orderedMap("功能完整性", 30, "界面与交互", 25,
                "代码质量", 20, "文档", 10, "创新性", 15));
        templates.put("桌面/工具", orderedMap("功能完整性", 35, "易用性", 20,
                "代码质量", 25, "文档", 20));
        templates.put("算法/题目", orderedMap("正确性", 40, "效率", 25,
                "代码质量", 20, "文档", 15));
        templates.put("静态站", orderedMap("内容完整", 30, "设计美观", 30,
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

    /** 构造保持插入顺序的维度映射（键为维度名，值为权重）。 */
    private static Map<String, Integer> orderedMap(Object... kvs) {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (int i = 0; i < kvs.length; i += 2) {
            m.put((String) kvs[i], (Integer) kvs[i + 1]);
        }
        return m;
    }

    /**
     * 历史库状态收敛（v1.32 任务制）：旧状态 IMPORTED/IN_REVIEW/PENDING 统一迁移为 SUBMITTED。
     * 必须在任何项目读取之前执行（JDBC 直改，避免 JPA 按旧枚举名反序列化失败）。
     */
    private void migrateLegacyProjectStatus() {
        try {
            int updated = jdbcTemplate.update(
                    "update projects set status=? where status in ('IMPORTED','IN_REVIEW','PENDING')",
                    "SUBMITTED");
            if (updated > 0) {
                log.info("历史项目状态迁移完成：{} 条 → SUBMITTED（仅教师可见）", updated);
            }
        } catch (Exception e) {
            // 新建库表还不存在时忽略
        }
    }

    /**
     * 内置体验任务 + 内置图书管理系统提交物（v1.32）：
     * 内置任务「内置体验任务（图书管理系统）」由初始教师发布并直接处于评分中（提交截止=评分开始=1 分钟前，
     * 评分截止=+3650 天），内置提交物挂在任务下，用于体验学生互评与教师看结果。
     * 旧库已存在内置提交物时补齐 task 关联与 SCORING 状态，不重复创建。
     */
    private void seedBuiltinLibraryProject() {
        User admin = userRepository.findByUsername("lht").orElse(null);
        ScoreTemplate template = templateRepository.findByName("通用Web").orElse(null);
        if (admin == null || template == null) {
            return;
        }
        Task builtinTask = ensureBuiltinTask(admin, template);
        Project existing = projectRepository.findAll().stream()
                .filter(p -> BUILTIN_LIBRARY_REPO_URL.equals(p.getRepoUrl()))
                .findFirst().orElse(null);
        if (existing != null) {
            boolean changed = false;
            if (existing.getTask() == null) {
                existing.setTask(builtinTask);
                changed = true;
            }
            if (existing.getTemplate() == null) {
                existing.setTemplate(template);
                changed = true;
            }
            if (existing.getStatus() != ProjectStatus.SCORING) {
                existing.setStatus(ProjectStatus.SCORING);
                changed = true;
            }
            if (existing.getSubmittedAt() == null) {
                existing.setSubmittedAt(existing.getCreatedAt());
                changed = true;
            }
            if (changed) {
                projectRepository.save(existing);
            }
            return;
        }

        Project p = new Project();
        p.setTitle("交互式图书管理系统（内置测试项目）");
        p.setDescription("文字版交互式图书管理系统：图书增删改查、分类检索、借阅/归还、预约、逾期提醒、读者管理、统计报表。"
                + "内嵌一次性数据库，沙箱每次启动重置为初始账号（教师 admin/admin123、读者 reader/123456），"
                + "用于内部测试与外部测试。（内置示例提交物，无需学生提交）");
        p.setRepoUrl(BUILTIN_LIBRARY_REPO_URL);
        p.setStatus(ProjectStatus.SCORING);
        p.setTask(builtinTask);
        p.setPublisher(admin);
        p.setTemplate(template);
        // 内置项目源码不落绝对路径：运行时由 RunEnvService 按工作目录定位 sandbox-apps/library-system
        p.setSourcePath(null);
        p.setRunCommand("java -jar target/library-system-1.0.0.jar --server.port={port}");
        p.setRunStatus(RunStatus.NOT_STARTED);
        p.setBuiltin(true);
        LocalDateTime now = LocalDateTime.now();
        p.setCreatedAt(now);
        p.setSubmittedAt(now);
        p.setLate(false);
        p = projectRepository.save(p);

        for (ScoreTemplateItem t : templateItemRepository.findByTemplateId(template.getId())) {
            ProjectTemplateItem item = new ProjectTemplateItem();
            item.setProject(p);
            item.setDimensionName(t.getDimensionName());
            item.setWeight(t.getWeight());
            projectTemplateItemRepository.save(item);
        }
        log.info("初始化内置体验任务与内置提交物：交互式图书管理系统");
    }

    /** 确保内置体验任务存在（按标题幂等查找）；新建时直接处于评分中，时间自洽。 */
    private Task ensureBuiltinTask(User admin, ScoreTemplate template) {
        for (Task t : taskRepository.findAll()) {
            if (BUILTIN_TASK_TITLE.equals(t.getTitle())) {
                return t;
            }
        }
        LocalDateTime now = LocalDateTime.now();
        Task t = new Task();
        t.setTitle(BUILTIN_TASK_TITLE);
        t.setDescription("内置体验任务：任务下已内置「交互式图书管理系统」提交物，用于体验学生互评与教师查看结果。"
                + "可在教师端查看提交物与评分结果，或按“教师发布任务 → 学生按任务提交 → 其他同学互评”的完整流程使用。");
        t.setPublisher(admin);
        t.setTemplate(template);
        t.setVisibleAt(now.minusMinutes(2));
        t.setSubmitDeadline(now.minusMinutes(1));
        t.setScoringStart(now.minusMinutes(1));
        t.setScoringDeadline(now.plusDays(3650));
        t.setAllowLate(false);
        t.setMaxSubmissions(1);
        t.setStatus(TaskStatus.SCORING);
        t.setCreatedAt(now);
        Task saved = taskRepository.save(t);
        log.info("初始化内置体验任务：{}（id={}，评分中）", BUILTIN_TASK_TITLE, saved.getId());
        return saved;
    }

    /**
     * 演示数据（v1.25 账号体系）：
     * - 3 位体验教师 teacher01~teacher03（TEACHER，密码 123456），体验教师端全流程；
     * - 3 位体验学生 student01~student03（STUDENT，密码 123456），体验学生端打分/提交项目。
     * - v1.15 起不再播种演示项目——项目只保留内置图书系统一个，其余一律由教师导入
     *   Git 仓库（在线运行由远程仓库承担，本地只评分）。
     * 幂等：逐个账号 findByUsername 判断，已存在则不重复创建（旧库有 demo01 也不会阻断新账号播种）。
     * E2E / 集成测试用 app.seed.demo=false 关闭，避免污染断言。
     */
    private void seedDemoData() {
        if (!demoSeedEnabled) {
            return;
        }

        int created = 0;
        // 3 位体验教师（非管理员，权限等同普通教师）
        for (int i = 1; i <= 3; i++) {
            created += seedDemoUser(String.format("teacher%02d", i), String.format("体验教师%02d", i), UserRole.TEACHER);
        }
        // 3 位体验学生
        for (int i = 1; i <= 3; i++) {
            created += seedDemoUser(String.format("student%02d", i), String.format("体验学生%02d", i), UserRole.STUDENT);
        }

        if (created > 0) {
            log.info("初始化演示数据：新建 {} 个账号（teacher01~03 / student01~03 / 123456）", created);
        }
    }

    /** 单个体验账号播种：已存在则跳过，返回是否新建。 */
    private int seedDemoUser(String username, String name, UserRole role) {
        if (userRepository.findByUsername(username).isPresent()) {
            return 0;
        }
        User u = new User();
        u.setUsername(username);
        u.setPassword(passwordEncoder.encode("123456"));
        u.setName(name);
        u.setRole(role);
        u.setCreatedAt(LocalDateTime.now().minusDays(20));
        userRepository.save(u);
        return 1;
    }
}
