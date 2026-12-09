package com.example.scoring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 接口集成测试（内存 H2 + 内置种子：教师 lht、5 套模板、1 个内置图书项目 PENDING）。
 *
 * 覆盖学生端主链路 + 本次修复的回归点：
 * - 角色裁剪：学生列表不得出现 reviewScore/reviewNote/runCommand（BUG-1）；
 * - F 可见性：评分中本人提交后实时可见、未提交者不可见，结束后全员公布；
 * - 打分计算：总分由后端按“接口返回的维度权重”计算（防维度映射错位，BUG-4）；
 * - 权限：学生导入/关闭评分/排名 403；
 * - 打分校验：未覆盖全部维度/越界分值/非评分中提交；
 * - 重新开启：已结束项目可再次开启（不限时）。
 *
 * 每个用例 @Transactional 回滚，互不污染；沙箱运行/代理链路由 E2E（scripts/e2e-smoke.sh）覆盖。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:apitest;DB_CLOSE_DELAY=-1",
        "app.run.data-dir=target/test-projects",
        "app.seed.demo=false"
})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Transactional
class ApiIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper om;

    // ---------- 辅助 ----------

    private JsonNode body(MvcResult r) throws Exception {
        return om.readTree(r.getResponse().getContentAsString());
    }

    private String token(String username, String password) throws Exception {
        String json = om.writeValueAsString(new LoginBody(username, password));
        MvcResult r = mvc.perform(post("/api/login")
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isOk())
                .andReturn();
        return body(r).path("data").path("token").asText();
    }

    private String register(String username, String password) throws Exception {
        String json = om.writeValueAsString(new LoginBody(username, password));
        MvcResult r = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isOk())
                .andReturn();
        return body(r).path("data").path("token").asText();
    }

    private JsonNode projects(String token) throws Exception {
        MvcResult r = mvc.perform(get("/api/projects").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        return body(r).path("data");
    }

    private JsonNode builtin(String token) throws Exception {
        JsonNode list = projects(token);
        for (JsonNode p : list) {
            if (p.path("builtin").asBoolean()) {
                return p;
            }
        }
        throw new AssertionError("未找到内置项目");
    }

    /** 按接口返回的维度顺序计算期望总分（与前端 score.js 算法一致）。 */
    private double expectedTotal(JsonNode project, int... values) {
        JsonNode items = project.path("templateItems");
        assertEquals(values.length, items.size(), "维度数与提交分值数不一致");
        double sum = 0;
        for (int i = 0; i < items.size(); i++) {
            sum += values[i] * items.get(i).path("weight").asInt();
        }
        return Math.round(sum / 100.0 * 10.0) / 10.0;
    }

    private JsonNode submit(String token, long projectId, JsonNode items, int... values) throws Exception {
        List<String> payloads = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            payloads.add("{\"projectTemplateItemId\":" + items.get(i).path("id").asLong()
                    + ",\"value\":" + values[i] + "}");
        }        String json = "{\"projectId\":" + projectId + ",\"items\":[" + String.join(",", payloads) + "]}";
        MvcResult r = mvc.perform(post("/api/scores")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isOk())
                .andReturn();
        return body(r).path("data");
    }

    // ---------- 用例 ----------

    @Test
    @DisplayName("种子数据：教师可登录，内置项目对教师可见且含评测分")
    void seedAdminAndBuiltin() throws Exception {
        String admin = token("lht", "123456");
        assertFalse(admin.isBlank(), "教师登录应返回 token");

        JsonNode p = builtin(admin);
        assertEquals("PENDING", p.path("status").asText(), "内置项目初始状态应为待评分");
        assertEquals(92.0, p.path("reviewScore").asDouble(), 0.001, "教师应看到评测分");
        assertTrue(p.path("templateItems").size() >= 1, "内置项目应含维度快照");
        assertTrue(p.path("runnable").asBoolean(), "内置项目有源码，应可运行");
        assertFalse(p.path("runCommand").asText().isBlank(), "教师应看到启动命令");
    }

    @Test
    @DisplayName("BUG-1 回归：学生项目列表彻底不含评测分/评测备注/启动命令")
    void userListHidesReviewFields() throws Exception {
        String u1 = register("u_hide", "1234");
        JsonNode p = builtin(u1);
        assertEquals("PENDING", p.path("status").asText());
        assertFalse(p.has("reviewScore"), "学生列表不得出现 reviewScore 字段");
        assertFalse(p.has("reviewNote"), "学生列表不得出现 reviewNote 字段");
        assertFalse(p.has("runCommand"), "学生列表不得出现 runCommand 字段");
        assertTrue(p.path("templateItems").size() == 5, "用户应能看到维度（打分表单需要）");
    }

    @Test
    @DisplayName("权限：学生导入项目/关闭评分/查看排名一律 403")
    void userForbiddenOnAdminApis() throws Exception {
        String u1 = register("u_forbid", "1234");
        long pid = builtin(u1).path("id").asLong();

        mvc.perform(post("/api/teacher/projects/import")
                        .header("Authorization", "Bearer " + u1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"repoUrl\":\"https://example.com/fake.git\",\"title\":\"t\",\"description\":\"d\",\"templateId\":1}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/projects/" + pid + "/close")
                        .header("Authorization", "Bearer " + u1))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/users/ranking")
                        .header("Authorization", "Bearer " + u1))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("登录身份选择：教师账号选学生身份 403，选教师身份 200，非法身份 400")
    void loginRequiresMatchingRole() throws Exception {
        mvc.perform(post("/api/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"lht\",\"password\":\"123456\",\"role\":\"STUDENT\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message", containsString("教师")));

        mvc.perform(post("/api/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"lht\",\"password\":\"123456\",\"role\":\"TEACHER\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.role").value("TEACHER"));

        mvc.perform(post("/api/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"lht\",\"password\":\"123456\",\"role\":\"BOSS\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("打分校验：非评分中 409；空维度/未知维度/越界分值 400")
    void scoreValidation() throws Exception {
        String u1 = register("u_val", "1234");
        JsonNode p = builtin(u1); // PENDING，未开启评分
        long pid = p.path("id").asLong();
        JsonNode dims = p.path("templateItems");

        // PENDING 不可打分
        String json = "{\"projectId\":" + pid + ",\"items\":[]}";
        mvc.perform(post("/api/scores").header("Authorization", "Bearer " + u1)
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isConflict());

        // 开启评分后：空维度 400
        String admin = token("lht", "123456");
        mvc.perform(post("/api/projects/" + pid + "/open").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"deadline\":null}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/scores").header("Authorization", "Bearer " + u1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":" + pid + ",\"items\":[]}"))
                .andExpect(status().isBadRequest());

        // 维度 id 不属于该项目 400
        mvc.perform(post("/api/scores").header("Authorization", "Bearer " + u1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":" + pid + ",\"items\":[{\"projectTemplateItemId\":999999,\"value\":80}]}"))
                .andExpect(status().isBadRequest());

        // 分值越界 400
        List<String> payloads = new ArrayList<>();
        for (int i = 0; i < dims.size(); i++) {
            payloads.add("{\"projectTemplateItemId\":" + dims.get(i).path("id").asLong() + ",\"value\":" + (i == 0 ? 150 : 80) + "}");
        }
        mvc.perform(post("/api/scores").header("Authorization", "Bearer " + u1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":" + pid + ",\"items\":[" + String.join(",", payloads) + "]}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("评分全流程：打分→更新→提交后实时 F→关闭公布→我的得分→排名")
    void scoringFlowFAndRanking() throws Exception {
        String admin = token("lht", "123456");
        JsonNode p = builtin(admin);
        long pid = p.path("id").asLong();
        JsonNode dims = p.path("templateItems");
        int n = dims.size();

        // 教师开启评分（不限时）
        mvc.perform(post("/api/projects/" + pid + "/open").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"deadline\":null}"))
                .andExpect(status().isOk());

        // v1.27：保留一名不评分的学生，使「全员评完」不成立，项目维持 SCORING 以验证实时 F；
        // 该学生同时用于验证项目结束后缺评扣分（u=0）。
        register("u_no_score", "1234");
        String u1 = register("u_score1", "1234");
        String u2 = register("u_score2", "1234");

        // 评分中、本人尚未提交：F 不可见（防照抄）
        JsonNode pScoring = builtin(u1);
        assertEquals("SCORING", pScoring.path("status").asText());
        assertFalse(pScoring.has("F"), "评分中 F 必须保密（字段不出现）");
        assertFalse(pScoring.has("reviewScore"));

        // u1 提交与更新，总分按接口返回的权重计算
        double t1 = expectedTotal(p, 90, 80, 70, 85, 75);
        JsonNode s1 = submit(u1, pid, dims, 90, 80, 70, 85, 75);
        assertEquals(t1, s1.path("totalScore").asDouble(), 0.001, "首次提交总分应等于按权重手算值");

        double t1b = expectedTotal(p, 100, 90, 80, 70, 60);
        JsonNode s1b = submit(u1, pid, dims, 100, 90, 80, 70, 60);
        assertEquals(t1b, s1b.path("totalScore").asDouble(), 0.001, "更新后总分应随之变化");

        // u2 打分（全 80）
        double t2 = expectedTotal(p, 80, 80, 80, 80, 80);
        assertEquals(t2, submit(u2, pid, dims, 80, 80, 80, 80, 80).path("totalScore").asDouble(), 0.001);

        // 本人提交后实时可见 F（手册：提交后实时显示当前 F）；F = 当前所有评分均分
        double fLive = Math.round((t1b + t2) / 2.0 * 10.0) / 10.0;
        JsonNode pAfterSubmit = builtin(u1);
        assertEquals("SCORING", pAfterSubmit.path("status").asText());
        assertEquals(fLive, pAfterSubmit.path("F").asDouble(), 0.001, "本人提交后应实时看到 F");

        // 我的得分（评分中：F/u 已实时可算）
        MvcResult myR = mvc.perform(get("/api/users/me/score").header("Authorization", "Bearer " + u1))
                .andExpect(status().isOk()).andReturn();
        JsonNode my = body(myR).path("data");
        assertEquals(1, my.path("rows").size());
        double u1acc = 100 - Math.abs(t1b - fLive);
        assertEquals(fLive, my.path("rows").get(0).path("F").asDouble(), 0.001, "评分中我的得分应带实时 F");
        assertEquals(u1acc, my.path("rows").get(0).path("u").asDouble(), 0.001, "评分中应实时算 u");

        // 教师关闭评分 → F 冻结公布
        mvc.perform(post("/api/projects/" + pid + "/close").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk());
        JsonNode pFinished = builtin(u1);
        assertEquals("FINISHED", pFinished.path("status").asText());
        double f = Math.round((t1b + t2) / 2.0 * 10.0) / 10.0;
        assertEquals(f, pFinished.path("F").asDouble(), 0.001, "关闭后 F 应公布且等于两用户均分");

        // 我的得分：u 与累计准确度
        MvcResult myR2 = mvc.perform(get("/api/users/me/score").header("Authorization", "Bearer " + u1))
                .andExpect(status().isOk()).andReturn();
        JsonNode my2 = body(myR2).path("data");
        assertEquals(u1acc, my2.path("rows").get(0).path("u").asDouble(), 0.001);
        assertEquals(1, my2.path("summary").path("count").asInt());
        assertEquals(Math.round(u1acc * 10.0) / 10.0, my2.path("summary").path("accuracy").asDouble(), 0.001);

        // 排名：教师可见且含 name（非 username），两名打分用户都在列
        MvcResult rankR = mvc.perform(get("/api/users/ranking").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk()).andReturn();
        JsonNode ranks = body(rankR).path("data");
        assertEquals(3, ranks.size(), "两名打分用户 + 一名缺评用户都应进入排名");
        double u2acc = 100 - Math.abs(t2 - f);
        boolean foundU1 = false, foundU2 = false, foundNoScore = false;
        for (JsonNode r : ranks) {
            double acc = r.path("accuracy").asDouble();
            String name = r.path("name").asText();
            if ("u_score1".equals(name) && Math.abs(acc - u1acc) < 0.001) {
                foundU1 = true;
            }
            if ("u_score2".equals(name) && Math.abs(acc - u2acc) < 0.001) {
                foundU2 = true;
            }
            if ("u_no_score".equals(name) && Math.abs(acc - 0.0) < 0.001) {
                foundNoScore = true; // v1.27 缺评扣分：u=0
            }
            assertTrue(r.has("name") && !r.has("username"), "排名行字段应为 name");
        }
        assertTrue(foundU1 && foundU2, "u1/u2 都应出现在排名中");
        assertTrue(foundNoScore, "v1.27：缺评评委 u_no_score 应记 0 分");
    }

    @Test
    @DisplayName("重新开启：已结束项目可再次进入评分（不限时），F 仅对已打分者实时可见")
    void reopenAfterFinished() throws Exception {
        String admin = token("lht", "123456");
        JsonNode p = builtin(admin);
        long pid = p.path("id").asLong();
        JsonNode dims = p.path("templateItems");

        mvc.perform(post("/api/projects/" + pid + "/open").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"deadline\":null}"))
                .andExpect(status().isOk());

        // 一位用户先打分，使项目有 F 可算；另留一名不评分学生避免全员评完自动冻结
        register("u_reopen_noscore", "1234");
        String scorer = register("u_reopen_scorer", "1234");
        int[] values = new int[dims.size()];
        java.util.Arrays.fill(values, 80);
        submit(scorer, pid, dims, values);

        mvc.perform(post("/api/projects/" + pid + "/close").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk());

        // 重新开启（不限时）
        mvc.perform(post("/api/projects/" + pid + "/open").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"deadline\":null}"))
                .andExpect(status().isOk());

        // 教师始终能看到评分中的实时 F
        JsonNode reopened = builtin(token("lht", "123456"));
        assertEquals("SCORING", reopened.path("status").asText());
        assertFalse(reopened.has("scoringDeadline"), "不限时项目不应出现截止时间字段");
        assertFalse(reopened.has("closedAt"), "重新开启后 closedAt 应清空");
        assertTrue(reopened.has("F"), "教师应看到评分中的实时 F");
        assertEquals(80.0, reopened.path("F").asDouble(), 0.001, "单条评分 F 应等于该评分");

        // 未打分的新用户看不到 F（重新开启后对未参与者保密）
        String outsider = register("u_reopen_outsider", "1234");
        assertFalse(builtin(outsider).has("F"), "未提交评分的用户不应看到评分中的 F");
    }

    @Test
    @DisplayName("截止时间校验：过去的截止时间直接 400")
    void openScoringRejectsPastDeadline() throws Exception {
        String admin = token("lht", "123456");
        JsonNode p = builtin(admin);
        long pid = p.path("id").asLong();
        mvc.perform(post("/api/projects/" + pid + "/open")
                        .header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"deadline\":\"2000-01-01T00:00:00\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("TC-SEC-AUTH-003 教师账号管理：仅管理员可列表/创建，普通教师 403（v1.26）")
    void teacherAccountsRequireAdmin() throws Exception {
        String admin = token("lht", "123456");

        // 管理员创建一名普通教师：角色 TEACHER，但 admin=false
        mvc.perform(post("/api/teacher/accounts")
                        .header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"t_plain\",\"password\":\"1234\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("TEACHER"))
                .andExpect(jsonPath("$.data.admin").value(false));

        String plain = token("t_plain", "1234");
        // 普通教师既不能查看教师列表，也不能创建教师账号
        mvc.perform(get("/api/teacher/accounts")
                        .header("Authorization", "Bearer " + plain))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message", containsString("管理员")));
        mvc.perform(post("/api/teacher/accounts")
                        .header("Authorization", "Bearer " + plain)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"t_forbidden\",\"password\":\"1234\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message", containsString("管理员")));

        // 越权创建未生效：该账号仍然无法登录
        mvc.perform(post("/api/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"t_forbidden\",\"password\":\"1234\"}"))
                .andExpect(status().isUnauthorized());

        // 管理员列表仍可用
        mvc.perform(get("/api/teacher/accounts")
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk());
    }

    // ---------- 请求体 ----------

    record LoginBody(String username, String password) {
    }
}
