package com.interview.it;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 集成测试（真实 MySQL test 库，Flyway 全量迁移 + FakeLLM）：
 * 覆盖注册→建会话→作答→结束→报告 全链路、token 落库语义、登录限流。
 * 库 interview_system_test 与开发库物理隔离；用例邮箱随机，可重复执行。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://localhost:3306/interview_system_test?createDatabaseIfNotExist=true&useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai",
        "interview.llm.provider=fake",
})
@AutoConfigureMockMvc
class FullFlowIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper om;
    @Autowired JdbcTemplate jdbc;

    private static final String API = "/api/v1";

    private String body(Object req) throws Exception {
        return om.writeValueAsString(req);
    }

    private String register(String email) throws Exception {
        MvcResult r = mvc.perform(post(API + "/auth/register")
                        .contentType("application/json")
                        .content(body(new java.util.LinkedHashMap<>() {{
                            put("email", email);
                            put("password", "abc12345");
                            put("displayName", "集成测试");
                        }})))
                .andExpect(status().isOk())
                .andReturn();
        return om.readTree(r.getResponse().getContentAsString()).path("token").asText();
    }

    private String firstItem(String token, long sessionId) throws Exception {
        MvcResult r = mvc.perform(get(API + "/sessions/" + sessionId).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode items = om.readTree(r.getResponse().getContentAsString()).path("questionItems");
        return items.get(0).path("id").asText();
    }

    @Test
    @DisplayName("全链路：注册→建会话→作答→结束→报告(轮询)→成长曲线")
    void fullChain() throws Exception {
        String token = register("it-" + UUID.randomUUID() + "@test.local");

        MvcResult created = mvc.perform(post(API + "/sessions")
                        .header("Authorization", "Bearer " + token)
                        .contentType("application/json")
                        .content(body(new java.util.LinkedHashMap<>() {{
                            put("positionId", 1);
                        }})))
                .andExpect(status().isCreated())
                .andReturn();
        long sessionId = om.readTree(created.getResponse().getContentAsString()).path("id").asLong();
        assertTrue(sessionId > 0);

        String itemId = firstItem(token, sessionId);
        mvc.perform(post(API + "/sessions/" + sessionId + "/answers")
                        .header("Authorization", "Bearer " + token)
                        .contentType("application/json")
                        .content(body(new java.util.LinkedHashMap<>() {{
                            put("questionItemId", Long.parseLong(itemId));
                            put("content", "先看执行计划确认索引使用，再补联合索引并用压测验证效果。");
                            put("answerToken", UUID.randomUUID().toString());
                            put("clientVersion", 1);
                        }})))
                .andExpect(status().isCreated());

        mvc.perform(post(API + "/sessions/" + sessionId + "/finish")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());

        // 报告已异步化：POST 立即返回（GENERATING），轮询 GET 直到 COMPLETED
        mvc.perform(post(API + "/sessions/" + sessionId + "/report")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());

        boolean completed = false;
        for (int i = 0; i < 40 && !completed; i++) {
            MvcResult rep = mvc.perform(get(API + "/sessions/" + sessionId + "/report")
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andReturn();
            completed = "COMPLETED".equals(om.readTree(rep.getResponse().getContentAsString()).path("status").asText());
            if (!completed) Thread.sleep(250);
        }
        assertTrue(completed, "报告 10s 内未完成（FakeLLM 应秒级完成）");

        mvc.perform(get(API + "/me/growth").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    @DisplayName("token 落库：行存在 / 改名即时生效 / 登出即 401")
    void tokenPersistence() throws Exception {
        String email = "ittok-" + UUID.randomUUID() + "@test.local";
        String token = register(email);

        Integer rows = jdbc.queryForObject(
                "SELECT COUNT(*) FROM auth_token WHERE token = ?", Integer.class, token);
        assertEquals(1, rows, "token 必须落库（重启不掉线的前提）");

        mvc.perform(put(API + "/auth/me")
                        .header("Authorization", "Bearer " + token)
                        .contentType("application/json")
                        .content(body(new java.util.LinkedHashMap<>() {{
                            put("displayName", "新名字");
                        }})))
                .andExpect(status().isOk());
        // resolve 每次从库读用户快照：改名后无需刷新 token 内容
        mvc.perform(get(API + "/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("新名字"));

        mvc.perform(post(API + "/auth/logout").header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());
        Integer after = jdbc.queryForObject(
                "SELECT COUNT(*) FROM auth_token WHERE token = ?", Integer.class, token);
        assertEquals(0, after, "登出必须删行");
        mvc.perform(get(API + "/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("登录限流：同一 IP+邮箱 1 分钟 5 次后 429")
    void loginRateLimited() throws Exception {
        String email = "itrl-" + UUID.randomUUID() + "@test.local";
        register(email);

        var wrong = new java.util.LinkedHashMap<String, Object>() {{
            put("email", email);
            put("password", "wrong-password");
        }};
        for (int i = 0; i < 5; i++) {
            mvc.perform(post(API + "/auth/login")
                            .contentType("application/json")
                            .content(body(wrong)))
                    .andExpect(status().isUnauthorized());
        }
        mvc.perform(post(API + "/auth/login")
                        .contentType("application/json")
                        .content(body(wrong)))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_MANY_ATTEMPTS"));
    }
}
