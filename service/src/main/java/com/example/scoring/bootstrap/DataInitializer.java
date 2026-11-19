package com.example.scoring.bootstrap;

import com.example.scoring.algorithm.ScoreCalculator;
import com.example.scoring.domain.Project;
import com.example.scoring.domain.ProjectStatus;
import com.example.scoring.domain.ProjectTemplateItem;
import com.example.scoring.domain.RunStatus;
import com.example.scoring.domain.Score;
import com.example.scoring.domain.ScoreItem;
import com.example.scoring.domain.ScoreTemplate;
import com.example.scoring.domain.ScoreTemplateItem;
import com.example.scoring.domain.User;
import com.example.scoring.domain.UserRole;
import com.example.scoring.domain.repository.ProjectRepository;
import com.example.scoring.domain.repository.ProjectTemplateItemRepository;
import com.example.scoring.domain.repository.ScoreItemRepository;
import com.example.scoring.domain.repository.ScoreRepository;
import com.example.scoring.domain.repository.ScoreTemplateItemRepository;
import com.example.scoring.domain.repository.ScoreTemplateRepository;
import com.example.scoring.domain.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 系统初始化数据（按需写入，互不依赖）：
 * 1. 初始教师 lht / 123456（users 为空时写入）；学生不预置，学生登录页自助注册。
 * 2. 预置 5 套评分模板（score_templates 为空时写入）：通用Web/小程序/桌面/算法/静态站。
 * 3. 内置测试项目：文字版交互式图书管理系统（内置源码位于 sandbox-apps/library-system，
 *    未导入同 repoUrl 项目时写入）：已通过内部评测（reviewScore 隐藏），可直接运行测试。
 * 4. 演示数据（app.seed.demo=true 时写入，E2E/单测关闭）：10 位演示学生 demo01~demo10（密码 123456）、
 *    2 个演示项目（1 已结束 + 1 评分中）及配套评分 —— 对应实操手册"至少 3 个项目、10 个用户、若干评分"。
 */
@Component
public class DataInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);

    public static final String BUILTIN_LIBRARY_REPO_URL = "builtin://library-system";

    /** 演示数据开关（默认开启；E2E 与集成测试通过 --app.seed.demo=false 关闭）。 */
    @Value("${app.seed.demo:true}")
    private boolean demoSeedEnabled;

    private final UserRepository userRepository;
    private final ProjectRepository projectRepository;
    private final ScoreTemplateRepository templateRepository;
    private final ScoreTemplateItemRepository templateItemRepository;
    private final ProjectTemplateItemRepository projectTemplateItemRepository;
    private final ScoreRepository scoreRepository;
    private final ScoreItemRepository scoreItemRepository;
    private final PasswordEncoder passwordEncoder;
    private final JdbcTemplate jdbcTemplate;

    public DataInitializer(UserRepository userRepository,
                           ProjectRepository projectRepository,
                           ScoreTemplateRepository templateRepository,
                           ScoreTemplateItemRepository templateItemRepository,
                           ProjectTemplateItemRepository projectTemplateItemRepository,
                           ScoreRepository scoreRepository,
                           ScoreItemRepository scoreItemRepository,
                           PasswordEncoder passwordEncoder,
                           JdbcTemplate jdbcTemplate) {
        this.userRepository = userRepository;
        this.projectRepository = projectRepository;
        this.templateRepository = templateRepository;
        this.templateItemRepository = templateItemRepository;
        this.projectTemplateItemRepository = projectTemplateItemRepository;
        this.scoreRepository = scoreRepository;
        this.scoreItemRepository = scoreItemRepository;
        this.passwordEncoder = passwordEncoder;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional
    public void run(String... args) {
        migrateLegacyRoles();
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
                + "内嵌一次性数据库，沙箱每次启动重置为初始账号（教师 admin/admin123、读者 reader/123456），"
                + "用于内部测试与外部测试。（v1.0 内置示例项目，无需教师手动添加）");
        p.setRepoUrl(BUILTIN_LIBRARY_REPO_URL);
        p.setStatus(ProjectStatus.PENDING);
        p.setPublisher(admin);
        p.setTemplate(template);
        p.setReviewScore(92.0);
        p.setReviewNote("内置示例项目，已通过内部评测（评测分仅教师可见，不计入最终成绩）");
        // 内置项目源码不落绝对路径：运行时由 RunEnvService 按工作目录定位 sandbox-apps/library-system
        p.setSourcePath(null);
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
        log.info("初始化内置测试项目：交互式图书管理系统（源码按工作目录定位 sandbox-apps/library-system）");
    }

    /**
     * 演示数据（实操手册"Mock 数据：至少 3 个项目、10 个用户、若干评分"的等价实现）：
     * - 10 位演示学生 demo01~demo10（密码 123456），可直接登录体验"我的得分/学生得分"；
     * - 1 个已结束项目（10 人评分，F 已公布）+ 1 个评分中项目（6 人评分，F 实时计算）；
     * - 连同内置图书项目，项目总数 = 3。
     * 幂等：demo01 已存在则跳过；E2E / 集成测试用 app.seed.demo=false 关闭，避免污染断言。
     * 演示项目不配置源码（runnable=false），前端不显示"运行测试"，只作为评分数据样例。
     */
    private void seedDemoData() {
        if (!demoSeedEnabled || userRepository.findByUsername("demo01").isPresent()) {
            return;
        }
        User admin = userRepository.findByUsername("lht").orElse(null);
        ScoreTemplate template = templateRepository.findByName("通用Web").orElse(null);
        if (admin == null || template == null) {
            return;
        }

        // 10 位演示学生（与内置项目共用同一批账号，登录即可看评分数据）
        List<User> demoUsers = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            User u = new User();
            u.setUsername(String.format("demo%02d", i));
            u.setPassword(passwordEncoder.encode("123456"));
            u.setName(String.format("演示学生%02d", i));
            u.setRole(UserRole.STUDENT);
            u.setCreatedAt(LocalDateTime.now().minusDays(20));
            demoUsers.add(userRepository.save(u));
        }

        // 项目 1：已结束（F 公布，10 人评分）
        Project finished = demoProject("校园二手交易平台（演示）",
                "面向校内学生的二手物品交易 Web 应用：商品发布、分类检索、站内留言、订单流转与信誉评价。"
                        + "教师演示用已结束项目，用于展示 F / u / 排名。",
                ProjectStatus.FINISHED, template, admin,
                LocalDateTime.now().minusDays(15), LocalDateTime.now().minusDays(2));
        seedScores(finished, template, demoUsers, new int[][]{
                {92, 88, 85, 90, 80},
                {85, 80, 82, 88, 75},
                {78, 75, 70, 80, 72},
                {88, 85, 90, 85, 82},
                {95, 92, 90, 95, 88},
                {70, 68, 72, 75, 65},
                {82, 80, 78, 85, 80},
                {90, 88, 92, 90, 85},
                {75, 72, 70, 78, 68},
                {86, 84, 80, 82, 78},
        });

        // 项目 2：评分中（6 人已打分，F 实时可见，截止时间 3 天后自动结束）
        Project scoring = demoProject("在线课程预约系统（演示）",
                "高校在线课程预约与签到系统：课程发布、名额控制、预约/取消、签到统计与教师端报表。"
                        + "教师演示用评分中项目，用于展示「提交后实时显示 F」。",
                ProjectStatus.SCORING, template, admin,
                LocalDateTime.now().minusDays(10), null);
        scoring.setScoringDeadline(LocalDateTime.now().plusDays(3));
        projectRepository.save(scoring);
        seedScores(scoring, template, demoUsers.subList(0, 6), new int[][]{
                {82, 80, 80, 85, 80},
                {85, 82, 80, 84, 78},
                {78, 76, 80, 80, 75},
                {88, 85, 82, 86, 80},
                {80, 78, 75, 82, 76},
                {84, 80, 78, 80, 78},
        });

        log.info("初始化演示数据：10 位用户（demo01~demo10 / 123456）+ 2 个演示项目（1 已结束 / 1 评分中）");
    }

    /** 创建演示项目主记录 + 维度快照（无源码，不可运行）。 */
    private Project demoProject(String title, String description, ProjectStatus status,
                                ScoreTemplate template, User admin,
                                LocalDateTime createdAt, LocalDateTime closedAt) {
        Project p = new Project();
        p.setTitle(title);
        p.setDescription(description);
        p.setRepoUrl("demo://" + (status == ProjectStatus.FINISHED ? "finished" : "scoring"));
        p.setStatus(status);
        p.setPublisher(admin);
        p.setTemplate(template);
        p.setReviewScore(90.0);
        p.setReviewNote("演示项目：教师内部评测已通过（评测分仅教师可见，不计入 F）");
        p.setSourcePath(null);
        p.setRunCommand(null);
        p.setRunStatus(RunStatus.NOT_STARTED);
        p.setBuiltin(false);
        p.setCreatedAt(createdAt);
        p.setClosedAt(closedAt);
        p = projectRepository.save(p);

        for (ScoreTemplateItem t : templateItemRepository.findByTemplateId(template.getId())) {
            ProjectTemplateItem item = new ProjectTemplateItem();
            item.setProject(p);
            item.setDimensionName(t.getDimensionName());
            item.setWeight(t.getWeight());
            projectTemplateItemRepository.save(item);
        }
        return p;
    }

    /** 按项目维度快照批量写入演示评分（总分统一用 ScoreCalculator 计算，保证与接口口径一致）。 */
    private void seedScores(Project project, ScoreTemplate template, List<User> users, int[][] values) {
        List<ProjectTemplateItem> dims = projectTemplateItemRepository.findByProjectId(project.getId());
        for (int i = 0; i < users.size(); i++) {
            List<ScoreCalculator.DimensionScore> ds = new ArrayList<>();
            for (int j = 0; j < dims.size(); j++) {
                ds.add(new ScoreCalculator.DimensionScore(values[i][j], dims.get(j).getWeight()));
            }
            Score score = new Score();
            score.setProject(project);
            score.setUser(users.get(i));
            score.setTotalScore(ScoreCalculator.weightedTotal(ds));
            score.setUpdatedAt(LocalDateTime.now().minusDays(5));
            Score saved = scoreRepository.save(score);

            for (int j = 0; j < dims.size(); j++) {
                ScoreItem item = new ScoreItem();
                item.setScore(saved);
                item.setProjectTemplateItem(dims.get(j));
                item.setValue(values[i][j]);
                scoreItemRepository.save(item);
            }
        }
    }
}
