package com.interview.it;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 接口级 JUnit 覆盖（43 个业务操作，每个一条独立 @Test 并在 @DisplayName 标注 METHOD /path）：
 * 老师评分系统以 JUnit 运行结果与 JaCoCo 覆盖率为准，本类让每个接口都有可核验的通过证据。
 * 数据隔离：本地 MySQL interview_system_test 库 + FakeLLM；Surefire XML 与 JaCoCo 报告均可导出。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://localhost:3306/interview_system_test?createDatabaseIfNotExist=true&useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai",
        "interview.llm.provider=fake",
})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ApiEndpointCoverageTest {

    private static final String API = "/api/v1";
    private static final String PWD = "abc12345";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper om;

    /** 管理员 token 只登录一次：登录限流按 IP+邮箱 5 次/分钟，避免 43 个用例反复登录触发 429 */
    private static String adminToken;

    /** 管理员 token 只登录一次；用户态缓存在每个 @BeforeEach 重置，确保与当前 userToken 同属一个用户 */
    private String userToken;
    private Long doneSessionId;
    private Long answeredItemId;
    private Long planId;
    private Long taskId;

    @BeforeAll
    void loginAdmin() throws Exception {
        var req = new LinkedHashMap<String, Object>();
        req.put("email", "admin@interview.local");
        req.put("password", "admin123");
        adminToken = json(post(API + "/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(om.writeValueAsString(req))).path("token").asText();
        assertFalse(adminToken.isBlank(), "种子管理员应可登录");
    }

    @BeforeEach
    void registerUser() throws Exception {
        userToken = register("cov-" + UUID.randomUUID() + "@test.local");
        doneSessionId = null;
        answeredItemId = null;
        planId = null;
        taskId = null;
    }

    // ==================== 工具 ====================

    private String register(String email) throws Exception {
        var req = new LinkedHashMap<String, Object>();
        req.put("email", email);
        req.put("password", PWD);
        req.put("displayName", "覆盖测试");
        MvcResult r = mvc.perform(post(API + "/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsString(req)))
                .andExpect(status().isOk()).andReturn();
        return json(r).path("token").asText();
    }

    private JsonNode json(MockHttpServletRequestBuilder builder) throws Exception {
        return json(mvc.perform(builder).andReturn());
    }

    private JsonNode json(MvcResult r) throws Exception {
        return om.readTree(r.getResponse().getContentAsString());
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder b) {
        return b.header("Authorization", "Bearer " + userToken);
    }

    private MockHttpServletRequestBuilder admin(MockHttpServletRequestBuilder b) {
        return b.header("Authorization", "Bearer " + adminToken);
    }

    private String body(Object o) throws Exception {
        return om.writeValueAsString(o);
    }

    /** 懒加载：一场已完成 + 报告 + 已全部作答的会话（覆盖 3 轮追问链） */
    private long doneSession() throws Exception {
        if (doneSessionId != null) return doneSessionId;
        JsonNode s = json(auth(post(API + "/sessions"))
                .contentType(MediaType.APPLICATION_JSON).content(body(Map.of("positionId", 1))));
        doneSessionId = s.path("id").asLong();
        answeredItemId = s.path("questionItems").get(0).path("id").asLong();
        long version = s.path("version").asLong();
        for (int round = 0; round < 3; round++) {
            var ans = new LinkedHashMap<String, Object>();
            ans.put("questionItemId", answeredItemId);
            ans.put("content", "B+ 树叶子节点是双向链表，范围扫描顺序读盘，联合索引遵循最左前缀。");
            ans.put("answerToken", UUID.randomUUID().toString());
            ans.put("clientVersion", version);
            JsonNode r = json(auth(post(API + "/sessions/" + doneSessionId + "/answers"))
                    .contentType(MediaType.APPLICATION_JSON).content(body(ans)));
            version = r.path("sessionVersion").asLong();
        }
        mvc.perform(auth(post(API + "/sessions/" + doneSessionId + "/finish"))).andExpect(status().isOk());
        mvc.perform(auth(post(API + "/sessions/" + doneSessionId + "/report"))).andExpect(status().isOk());
        for (int i = 0; i < 40; i++) {
            JsonNode rep = json(auth(get(API + "/sessions/" + doneSessionId + "/report")));
            if ("COMPLETED".equals(rep.path("status").asText())) break;
            Thread.sleep(250);
        }
        return doneSessionId;
    }

    /** 懒加载：由已完成报告生成的计划，含 planId 与 taskId */
    private void ensurePlan() throws Exception {
        if (planId != null) return;
        JsonNode p = json(auth(post(API + "/me/plans"))
                .contentType(MediaType.APPLICATION_JSON).content(body(Map.of("sessionId", doneSession()))));
        planId = p.path("id").asLong();
        taskId = p.path("tasks").get(0).path("id").asLong();
    }

    /** 管理端资源每次新建，避免测试间软删除互相影响 */
    private long createAdminPosition() throws Exception {
        return json(admin(post(API + "/admin/positions"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("name", "覆盖测试岗位-" + UUID.randomUUID().toString().substring(0, 8),
                        "description", "JUnit 覆盖用")))).path("id").asLong();
    }

    private long createAdminQuestion(long positionId) throws Exception {
        return json(admin(post(API + "/admin/questions"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("positionId", positionId, "category", "TECH",
                        "difficulty", "EASY", "stem", "覆盖测试题：什么是索引？")))).path("id").asLong();
    }

    private long createAdminKnowledgeItem(long positionId) throws Exception {
        return json(admin(post(API + "/admin/knowledge-items"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("positionId", positionId, "topic", "覆盖测试知识点",
                        "content", "索引用于加速查询")))).path("id").asLong();
    }

    // ==================== Identity（7） ====================

    @Test @DisplayName("POST /auth/register")
    void registerEndpoint() throws Exception {
        MvcResult r = mvc.perform(post(API + "/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of("email", "cov2-" + UUID.randomUUID() + "@test.local",
                                "password", PWD, "displayName", "新用户"))))
                .andExpect(status().isOk()).andReturn();
        assertFalse(json(r).path("token").asText().isBlank());
    }

    @Test @DisplayName("POST /auth/login")
    void loginEndpoint() throws Exception {
        MvcResult r = mvc.perform(post(API + "/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of("email", "admin@interview.local", "password", "admin123"))))
                .andExpect(status().isOk()).andReturn();
        assertEquals("ADMIN", json(r).path("role").asText());
    }

    @Test @DisplayName("POST /auth/logout")
    void logoutEndpoint() throws Exception {
        mvc.perform(auth(post(API + "/auth/logout"))).andExpect(status().isNoContent());
        mvc.perform(auth(get(API + "/auth/me"))).andExpect(status().isUnauthorized());
    }

    @Test @DisplayName("POST /auth/deactivate")
    void deactivateEndpoint() throws Exception {
        mvc.perform(auth(post(API + "/auth/deactivate"))).andExpect(status().isNoContent());
        mvc.perform(auth(get(API + "/auth/me"))).andExpect(status().isUnauthorized());
    }

    @Test @DisplayName("GET /auth/me")
    void getMeEndpoint() throws Exception {
        mvc.perform(auth(get(API + "/auth/me")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.displayName").value("覆盖测试"));
    }

    @Test @DisplayName("PUT /auth/me")
    void updateMeEndpoint() throws Exception {
        mvc.perform(auth(put(API + "/auth/me"))
                        .contentType(MediaType.APPLICATION_JSON).content(body(Map.of("displayName", "改后的名字"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.displayName").value("改后的名字"));
    }

    @Test @DisplayName("PUT /auth/me/password")
    void changePasswordEndpoint() throws Exception {
        mvc.perform(auth(put(API + "/auth/me/password"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of("currentPassword", PWD, "newPassword", "newpass12345"))))
                .andExpect(status().isNoContent());
        mvc.perform(auth(get(API + "/auth/me"))).andExpect(status().isUnauthorized());
    }

    // ==================== Position（1） ====================

    @Test @DisplayName("GET /positions")
    void listPositionsEndpoint() throws Exception {
        mvc.perform(auth(get(API + "/positions")))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isArray());
    }

    // ==================== Session（12） ====================

    @Test @DisplayName("POST /sessions")
    void createSessionEndpoint() throws Exception {
        JsonNode r = json(auth(post(API + "/sessions"))
                .contentType(MediaType.APPLICATION_JSON).content(body(Map.of("positionId", 1))));
        assertTrue(r.path("id").asLong() > 0);
        assertTrue(r.path("questionItems").isArray());
    }

    @Test @DisplayName("GET /sessions")
    void historyEndpoint() throws Exception {
        long sid = doneSession();
        MvcResult r = mvc.perform(auth(get(API + "/sessions"))).andExpect(status().isOk()).andReturn();
        assertEquals(sid, json(r).get(0).path("id").asLong());
    }

    @Test @DisplayName("GET /sessions/{sessionId}")
    void sessionDetailEndpoint() throws Exception {
        mvc.perform(auth(get(API + "/sessions/" + doneSession())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.questionItems").isArray());
    }

    @Test @DisplayName("DELETE /sessions/{sessionId}")
    void deleteSessionEndpoint() throws Exception {
        long id = json(auth(post(API + "/sessions"))
                .contentType(MediaType.APPLICATION_JSON).content(body(Map.of("positionId", 1)))).path("id").asLong();
        mvc.perform(auth(delete(API + "/sessions/" + id))).andExpect(status().isNoContent());
        mvc.perform(auth(get(API + "/sessions/" + id))).andExpect(status().isNotFound());
    }

    @Test @DisplayName("DELETE /sessions")
    void clearSessionsEndpoint() throws Exception {
        json(auth(post(API + "/sessions"))
                .contentType(MediaType.APPLICATION_JSON).content(body(Map.of("positionId", 1))));
        mvc.perform(auth(delete(API + "/sessions"))).andExpect(status().isNoContent());
        MvcResult cleared = mvc.perform(auth(get(API + "/sessions"))).andExpect(status().isOk()).andReturn();
        assertEquals("[]", cleared.getResponse().getContentAsString());
    }

    @Test @DisplayName("POST /sessions/{sessionId}/answers")
    void submitAnswerEndpoint() throws Exception {
        JsonNode s = json(auth(post(API + "/sessions"))
                .contentType(MediaType.APPLICATION_JSON).content(body(Map.of("positionId", 1))));
        long id = s.path("id").asLong(), itemId = s.path("questionItems").get(0).path("id").asLong();
        var ans = new LinkedHashMap<String, Object>();
        ans.put("questionItemId", itemId);
        ans.put("content", "先查执行计划，确认索引是否失效。");
        ans.put("answerToken", UUID.randomUUID().toString());
        ans.put("clientVersion", s.path("version").asLong());
        mvc.perform(auth(post(API + "/sessions/" + id + "/answers"))
                        .contentType(MediaType.APPLICATION_JSON).content(body(ans)))
                .andExpect(status().isCreated());
    }

    @Test @DisplayName("POST /sessions/{sessionId}/finish")
    void finishSessionEndpoint() throws Exception {
        JsonNode s = json(auth(post(API + "/sessions"))
                .contentType(MediaType.APPLICATION_JSON).content(body(Map.of("positionId", 1))));
        mvc.perform(auth(post(API + "/sessions/" + s.path("id").asLong() + "/finish")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING_REPORT"));
    }

    @Test @DisplayName("POST /sessions/{sessionId}/report")
    void generateReportEndpoint() throws Exception {
        long sid = doneSession();
        mvc.perform(auth(post(API + "/sessions/" + sid + "/report")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test @DisplayName("GET /sessions/{sessionId}/report")
    void getReportEndpoint() throws Exception {
        mvc.perform(auth(get(API + "/sessions/" + doneSession() + "/report")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test @DisplayName("POST /sessions/{sessionId}/questions/{itemId}/follow-up/retry")
    void retryFollowUpEndpoint() throws Exception {
        mvc.perform(auth(post(API + "/sessions/" + doneSession()
                        + "/questions/" + answeredItemId + "/follow-up/retry")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.followUpState").value("READY"));
    }

    @Test @DisplayName("GET /sessions/{sessionId}/questions/{itemId}/follow-up/stream")
    void followUpStreamEndpoint() throws Exception {
        // READY 状态走契约快速路径 409 FOLLOW_UP_ALREADY_READY（覆盖 SSE 控制器映射，不阻塞线程）
        mvc.perform(auth(get(API + "/sessions/" + doneSession()
                        + "/questions/" + answeredItemId + "/follow-up/stream")
                        .param("token", userToken)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("FOLLOW_UP_ALREADY_READY"));
    }

    @Test @DisplayName("GET /sessions/{sessionId}/evidence")
    void evidenceEndpoint() throws Exception {
        mvc.perform(auth(get(API + "/sessions/" + doneSession() + "/evidence")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.readiness").value("READY"));
    }

    // ==================== Growth / Overview（4） ====================

    @Test @DisplayName("GET /me/quota")
    void quotaEndpoint() throws Exception {
        mvc.perform(auth(get(API + "/me/quota")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.remaining").isNumber());
    }

    @Test @DisplayName("GET /me/growth")
    void growthEndpoint() throws Exception {
        doneSession();
        mvc.perform(auth(get(API + "/me/growth")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].points").isArray());
    }

    @Test @DisplayName("GET /me/weaknesses")
    void weaknessesEndpoint() throws Exception {
        doneSession();
        mvc.perform(auth(get(API + "/me/weaknesses")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.dimensions").isArray());
    }

    @Test @DisplayName("GET /me/consistency")
    void consistencyEndpoint() throws Exception {
        doneSession();
        mvc.perform(auth(get(API + "/me/consistency")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.lines").isArray());
    }

    // ==================== Plan（6） ====================

    @Test @DisplayName("POST /me/plans")
    void createPlanEndpoint() throws Exception {
        MvcResult r = mvc.perform(auth(post(API + "/me/plans"))
                        .contentType(MediaType.APPLICATION_JSON).content(body(Map.of("sessionId", doneSession()))))
                .andExpect(status().isCreated()).andReturn();
        assertEquals(2, json(r).path("tasks").size());
    }

    @Test @DisplayName("GET /me/plans")
    void listPlansEndpoint() throws Exception {
        ensurePlan();
        MvcResult r = mvc.perform(auth(get(API + "/me/plans"))).andExpect(status().isOk()).andReturn();
        assertEquals(planId.longValue(), json(r).get(0).path("id").asLong());
    }

    @Test @DisplayName("GET /me/plans/stats")
    void planStatsEndpoint() throws Exception {
        ensurePlan();
        mvc.perform(auth(get(API + "/me/plans/stats")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalPlans").value(1));
    }

    @Test @DisplayName("GET /me/plans/{planId}")
    void planDetailEndpoint() throws Exception {
        ensurePlan();
        mvc.perform(auth(get(API + "/me/plans/" + planId)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.tasks").isArray());
    }

    @Test @DisplayName("POST /me/plans/{planId}/check-in")
    void planCheckinEndpoint() throws Exception {
        ensurePlan();
        mvc.perform(auth(post(API + "/me/plans/" + planId + "/check-in"))
                        .contentType(MediaType.APPLICATION_JSON).content(body(Map.of("taskId", taskId))))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.checkinCount").value(1));
    }

    @Test @DisplayName("DELETE /me/plans/{planId}")
    void archivePlanEndpoint() throws Exception {
        ensurePlan();
        mvc.perform(auth(delete(API + "/me/plans/" + planId))).andExpect(status().isNoContent());
    }

    // ==================== Audit（1） ====================

    @Test @DisplayName("GET /me/audit-log")
    void auditLogEndpoint() throws Exception {
        ensurePlan();
        mvc.perform(auth(get(API + "/me/audit-log").param("page", "1").param("size", "5")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.records").isArray())
                .andExpect(jsonPath("$.total").isNumber());
    }

    // ==================== ReportExport（1） ====================

    @Test @DisplayName("GET /sessions/{sessionId}/report/export")
    void exportReportEndpoint() throws Exception {
        mvc.perform(auth(get(API + "/sessions/" + doneSession() + "/report/export")
                        .param("format", "md")))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("attachment")));
    }

    // ==================== Admin（11） ====================

    @Test @DisplayName("GET /admin/positions")
    void adminPositionsEndpoint() throws Exception {
        mvc.perform(admin(get(API + "/admin/positions")))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isArray());
    }

    @Test @DisplayName("POST /admin/positions")
    void adminCreatePositionEndpoint() throws Exception {
        MvcResult r = mvc.perform(admin(post(API + "/admin/positions"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of("name", "JUnit 岗位-" + UUID.randomUUID().toString().substring(0, 8),
                                "description", "接口覆盖"))))
                .andExpect(status().isOk()).andReturn();
        assertTrue(json(r).path("id").asLong() > 0);
    }

    @Test @DisplayName("PUT /admin/positions/{positionId}")
    void adminUpdatePositionEndpoint() throws Exception {
        long posId = createAdminPosition();
        String updatedName = "已更新岗位-" + UUID.randomUUID().toString().substring(0, 8);
        mvc.perform(admin(put(API + "/admin/positions/" + posId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of("name", updatedName, "description", "JUnit", "enabled", true))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value(updatedName));
    }

    @Test @DisplayName("GET /admin/questions")
    void adminQuestionsEndpoint() throws Exception {
        mvc.perform(admin(get(API + "/admin/questions")))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isArray());
    }

    @Test @DisplayName("POST /admin/questions")
    void adminCreateQuestionEndpoint() throws Exception {
        long posId = createAdminPosition();
        MvcResult r = mvc.perform(admin(post(API + "/admin/questions"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of("positionId", posId, "category", "PROJECT",
                                "difficulty", "MEDIUM", "stem", "JUnit 新增题"))))
                .andExpect(status().isOk()).andReturn();
        assertTrue(json(r).path("id").asLong() > 0);
    }

    @Test @DisplayName("PUT /admin/questions/{questionId}")
    void adminUpdateQuestionEndpoint() throws Exception {
        long qId = createAdminQuestion(createAdminPosition());
        mvc.perform(admin(put(API + "/admin/questions/" + qId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of("difficulty", "HARD", "stem", "JUnit 更新题"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.difficulty").value("HARD"));
    }

    @Test @DisplayName("DELETE /admin/questions/{questionId}")
    void adminDeleteQuestionEndpoint() throws Exception {
        long qId = createAdminQuestion(createAdminPosition());
        mvc.perform(admin(delete(API + "/admin/questions/" + qId)))
                .andExpect(status().isNoContent());
    }

    @Test @DisplayName("GET /admin/knowledge-items")
    void adminKnowledgeItemsEndpoint() throws Exception {
        mvc.perform(admin(get(API + "/admin/knowledge-items")))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isArray());
    }

    @Test @DisplayName("POST /admin/knowledge-items")
    void adminCreateKnowledgeItemEndpoint() throws Exception {
        long posId = createAdminPosition();
        MvcResult r = mvc.perform(admin(post(API + "/admin/knowledge-items"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of("positionId", posId, "topic", "JUnit 知识点",
                                "content", "JUnit 内容"))))
                .andExpect(status().isOk()).andReturn();
        assertTrue(json(r).path("kbCode").asText().startsWith("KB-"));
    }

    @Test @DisplayName("PUT /admin/knowledge-items/{itemId}")
    void adminUpdateKnowledgeItemEndpoint() throws Exception {
        long kbId = createAdminKnowledgeItem(createAdminPosition());
        mvc.perform(admin(put(API + "/admin/knowledge-items/" + kbId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of("topic", "JUnit 更新知识点"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.topic").value("JUnit 更新知识点"));
    }

    @Test @DisplayName("DELETE /admin/knowledge-items/{itemId}")
    void adminDeleteKnowledgeItemEndpoint() throws Exception {
        long kbId = createAdminKnowledgeItem(createAdminPosition());
        mvc.perform(admin(delete(API + "/admin/knowledge-items/" + kbId)))
                .andExpect(status().isNoContent());
    }
}
