# 接口级 JUnit 通过证据（43 个业务接口）

生成时间：2026-12-23T03:17:45.058Z

- 执行命令：`mvn -f interview-backend/pom.xml test`
- JUnit 总数：**113**，通过 **113**，失败 **0**
- 接口级独立用例：**43 / 43 全部 PASSED**
- 测试类：`interview-backend/src/test/java/com/interview/it/ApiEndpointCoverageTest.java`
- 原始 Surefire XML：`docs/evidence/junit/`（逐条 testcase 含 status / time）
- JaCoCo：`docs/evidence/jacoco/index.html`（覆盖率指令 80.84%、行 83.88%、方法 83.33%）

| # | 接口 (METHOD /path) | JUnit @Test 方法 | 结果 | 耗时(s) |
|---|---|---|---|---|
| 1 | `DELETE /admin/knowledge-items/{itemId}` | `adminDeleteKnowledgeItemEndpoint()` | PASSED | 0.095 |
| 2 | `DELETE /admin/questions/{questionId}` | `adminDeleteQuestionEndpoint()` | PASSED | 0.098 |
| 3 | `DELETE /me/plans/{planId}` | `archivePlanEndpoint()` | PASSED | 0.459 |
| 4 | `DELETE /sessions` | `clearSessionsEndpoint()` | PASSED | 0.110 |
| 5 | `DELETE /sessions/{sessionId}` | `deleteSessionEndpoint()` | PASSED | 0.107 |
| 6 | `GET /admin/knowledge-items` | `adminKnowledgeItemsEndpoint()` | PASSED | 0.070 |
| 7 | `GET /admin/positions` | `adminPositionsEndpoint()` | PASSED | 0.070 |
| 8 | `GET /admin/questions` | `adminQuestionsEndpoint()` | PASSED | 0.079 |
| 9 | `GET /auth/me` | `getMeEndpoint()` | PASSED | 0.068 |
| 10 | `GET /me/audit-log` | `auditLogEndpoint()` | PASSED | 0.547 |
| 11 | `GET /me/consistency` | `consistencyEndpoint()` | PASSED | 0.470 |
| 12 | `GET /me/growth` | `growthEndpoint()` | PASSED | 0.473 |
| 13 | `GET /me/plans` | `listPlansEndpoint()` | PASSED | 0.453 |
| 14 | `GET /me/plans/{planId}` | `planDetailEndpoint()` | PASSED | 0.463 |
| 15 | `GET /me/plans/stats` | `planStatsEndpoint()` | PASSED | 0.993 |
| 16 | `GET /me/quota` | `quotaEndpoint()` | PASSED | 0.075 |
| 17 | `GET /me/weaknesses` | `weaknessesEndpoint()` | PASSED | 0.464 |
| 18 | `GET /positions` | `listPositionsEndpoint()` | PASSED | 0.195 |
| 19 | `GET /sessions` | `historyEndpoint()` | PASSED | 0.519 |
| 20 | `GET /sessions/{sessionId}` | `sessionDetailEndpoint()` | PASSED | 0.443 |
| 21 | `GET /sessions/{sessionId}/evidence` | `evidenceEndpoint()` | PASSED | 0.530 |
| 22 | `GET /sessions/{sessionId}/questions/{itemId}/follow-up/stream` | `followUpStreamEndpoint()` | PASSED | 0.464 |
| 23 | `GET /sessions/{sessionId}/report` | `getReportEndpoint()` | PASSED | 0.471 |
| 24 | `GET /sessions/{sessionId}/report/export` | `exportReportEndpoint()` | PASSED | 0.494 |
| 25 | `POST /admin/knowledge-items` | `adminCreateKnowledgeItemEndpoint()` | PASSED | 0.083 |
| 26 | `POST /admin/positions` | `adminCreatePositionEndpoint()` | PASSED | 0.075 |
| 27 | `POST /admin/questions` | `adminCreateQuestionEndpoint()` | PASSED | 0.082 |
| 28 | `POST /auth/deactivate` | `deactivateEndpoint()` | PASSED | 0.097 |
| 29 | `POST /auth/login` | `loginEndpoint()` | PASSED | 0.118 |
| 30 | `POST /auth/logout` | `logoutEndpoint()` | PASSED | 0.078 |
| 31 | `POST /auth/register` | `registerEndpoint()` | PASSED | 0.119 |
| 32 | `POST /me/plans` | `createPlanEndpoint()` | PASSED | 0.450 |
| 33 | `POST /me/plans/{planId}/check-in` | `planCheckinEndpoint()` | PASSED | 0.478 |
| 34 | `POST /sessions` | `createSessionEndpoint()` | PASSED | 0.084 |
| 35 | `POST /sessions/{sessionId}/answers` | `submitAnswerEndpoint()` | PASSED | 0.107 |
| 36 | `POST /sessions/{sessionId}/finish` | `finishSessionEndpoint()` | PASSED | 0.104 |
| 37 | `POST /sessions/{sessionId}/questions/{itemId}/follow-up/retry` | `retryFollowUpEndpoint()` | PASSED | 0.431 |
| 38 | `POST /sessions/{sessionId}/report` | `generateReportEndpoint()` | PASSED | 0.440 |
| 39 | `PUT /admin/knowledge-items/{itemId}` | `adminUpdateKnowledgeItemEndpoint()` | PASSED | 0.129 |
| 40 | `PUT /admin/positions/{positionId}` | `adminUpdatePositionEndpoint()` | PASSED | 0.089 |
| 41 | `PUT /admin/questions/{questionId}` | `adminUpdateQuestionEndpoint()` | PASSED | 0.095 |
| 42 | `PUT /auth/me` | `updateMeEndpoint()` | PASSED | 0.082 |
| 43 | `PUT /auth/me/password` | `changePasswordEndpoint()` | PASSED | 0.242 |

## 说明

- 每个业务接口对应一个独立 `@Test`，`@DisplayName` 与 `docs/openapi.yaml` 的路径+方法一一对应。
- 集成测试使用本地 MySQL `interview_system_test` 库与 `interview.llm.provider=fake`，每个用例注册独立用户并独立构造数据，避免测试间状态污染。
- 管理端删除接口按 `docs/openapi.yaml` 契约返回 `204 No Content`。
