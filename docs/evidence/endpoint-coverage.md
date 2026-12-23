# 接口级 JUnit 通过证据（43 个业务接口）

生成时间：2026-12-23T03:47:18.568Z

- 执行命令：`mvn -f interview-backend/pom.xml test`
- JUnit 总数：**131**，通过 **131**，失败 **0**
- 接口级独立用例：**61 / 61 全部 PASSED**
- 测试类：`interview-backend/src/test/java/com/interview/it/ApiEndpointCoverageTest.java`
- 原始 Surefire XML：`docs/evidence/junit/`（逐条 testcase 含 status / time）
- JaCoCo：`docs/evidence/jacoco/index.html`（覆盖率指令 79.48%、行 82.05%、方法 82.68%）

| # | 接口 (METHOD /path) | JUnit @Test 方法 | 结果 | 耗时(s) |
|---|---|---|---|---|
| 1 | `DELETE /admin/knowledge-items/{itemId}` | `adminDeleteKnowledgeItemEndpoint()` | PASSED | 0.092 |
| 2 | `DELETE /admin/questions/{questionId}` | `adminDeleteQuestionEndpoint()` | PASSED | 0.096 |
| 3 | `DELETE /me/favorites/{questionId}` | `favoriteRemoveEndpoint()` | PASSED | 0.078 |
| 4 | `DELETE /me/papers/{paperId}` | `paperDeleteEndpoint()` | PASSED | 0.091 |
| 5 | `DELETE /me/plans/{planId}` | `archivePlanEndpoint()` | PASSED | 0.453 |
| 6 | `DELETE /sessions` | `clearSessionsEndpoint()` | PASSED | 0.104 |
| 7 | `DELETE /sessions/{sessionId}` | `deleteSessionEndpoint()` | PASSED | 0.103 |
| 8 | `GET /admin/knowledge-items` | `adminKnowledgeItemsEndpoint()` | PASSED | 0.076 |
| 9 | `GET /admin/positions` | `adminPositionsEndpoint()` | PASSED | 0.068 |
| 10 | `GET /admin/positions/{positionId}/jd` | `adminGetJdEndpoint()` | PASSED | 0.122 |
| 11 | `GET /admin/positions/{positionId}/jd/match-preview` | `adminJdPreviewEndpoint()` | PASSED | 0.117 |
| 12 | `GET /admin/questions` | `adminQuestionsEndpoint()` | PASSED | 0.081 |
| 13 | `GET /auth/me` | `getMeEndpoint()` | PASSED | 0.067 |
| 14 | `GET /me/audit-log` | `auditLogEndpoint()` | PASSED | 0.537 |
| 15 | `GET /me/consistency` | `consistencyEndpoint()` | PASSED | 0.443 |
| 16 | `GET /me/favorites` | `favoritesListEndpoint()` | PASSED | 0.068 |
| 17 | `GET /me/growth` | `growthEndpoint()` | PASSED | 0.455 |
| 18 | `GET /me/papers` | `papersListEndpoint()` | PASSED | 0.068 |
| 19 | `GET /me/papers/{paperId}` | `paperDetailEndpoint()` | PASSED | 0.106 |
| 20 | `GET /me/plans` | `listPlansEndpoint()` | PASSED | 0.445 |
| 21 | `GET /me/plans/{planId}` | `planDetailEndpoint()` | PASSED | 0.461 |
| 22 | `GET /me/plans/stats` | `planStatsEndpoint()` | PASSED | 0.927 |
| 23 | `GET /me/quota` | `quotaEndpoint()` | PASSED | 0.077 |
| 24 | `GET /me/review-queue` | `reviewQueueListEndpoint()` | PASSED | 0.087 |
| 25 | `GET /me/weaknesses` | `weaknessesEndpoint()` | PASSED | 0.457 |
| 26 | `GET /positions` | `listPositionsEndpoint()` | PASSED | 0.213 |
| 27 | `GET /positions/{positionId}/jd` | `publicJdEndpoint()` | PASSED | 0.182 |
| 28 | `GET /positions/{positionId}/questions` | `positionQuestionsEndpoint()` | PASSED | 0.069 |
| 29 | `GET /sessions` | `historyEndpoint()` | PASSED | 0.521 |
| 30 | `GET /sessions/{sessionId}` | `sessionDetailEndpoint()` | PASSED | 0.420 |
| 31 | `GET /sessions/{sessionId}/evidence` | `evidenceEndpoint()` | PASSED | 0.483 |
| 32 | `GET /sessions/{sessionId}/questions/{itemId}/follow-up/stream` | `followUpStreamEndpoint()` | PASSED | 0.459 |
| 33 | `GET /sessions/{sessionId}/report` | `getReportEndpoint()` | PASSED | 0.467 |
| 34 | `GET /sessions/{sessionId}/report/export` | `exportReportEndpoint()` | PASSED | 0.484 |
| 35 | `POST /admin/knowledge-items` | `adminCreateKnowledgeItemEndpoint()` | PASSED | 0.084 |
| 36 | `POST /admin/positions` | `adminCreatePositionEndpoint()` | PASSED | 0.071 |
| 37 | `POST /admin/questions` | `adminCreateQuestionEndpoint()` | PASSED | 0.080 |
| 38 | `POST /auth/deactivate` | `deactivateEndpoint()` | PASSED | 0.096 |
| 39 | `POST /auth/login` | `loginEndpoint()` | PASSED | 0.122 |
| 40 | `POST /auth/logout` | `logoutEndpoint()` | PASSED | 0.075 |
| 41 | `POST /auth/register` | `registerEndpoint()` | PASSED | 0.124 |
| 42 | `POST /me/favorites` | `favoriteAddEndpoint()` | PASSED | 0.083 |
| 43 | `POST /me/papers` | `paperCreateEndpoint()` | PASSED | 0.082 |
| 44 | `POST /me/papers/{paperId}/sessions` | `paperStartSessionEndpoint()` | PASSED | 0.101 |
| 45 | `POST /me/plans` | `createPlanEndpoint()` | PASSED | 0.429 |
| 46 | `POST /me/plans/{planId}/check-in` | `planCheckinEndpoint()` | PASSED | 0.463 |
| 47 | `POST /me/review-queue/{id}/defer` | `reviewQueueDeferEndpoint()` | PASSED | 0.085 |
| 48 | `POST /me/review-queue/{id}/drill` | `reviewQueueDrillEndpoint()` | PASSED | 0.109 |
| 49 | `POST /me/review-queue/{id}/master` | `reviewQueueMasterEndpoint()` | PASSED | 0.103 |
| 50 | `POST /me/review-queue/from-weaknesses` | `reviewQueueImportEndpoint()` | PASSED | 0.463 |
| 51 | `POST /sessions` | `createSessionEndpoint()` | PASSED | 0.084 |
| 52 | `POST /sessions/{sessionId}/answers` | `submitAnswerEndpoint()` | PASSED | 0.104 |
| 53 | `POST /sessions/{sessionId}/finish` | `finishSessionEndpoint()` | PASSED | 0.102 |
| 54 | `POST /sessions/{sessionId}/questions/{itemId}/follow-up/retry` | `retryFollowUpEndpoint()` | PASSED | 0.432 |
| 55 | `POST /sessions/{sessionId}/report` | `generateReportEndpoint()` | PASSED | 0.432 |
| 56 | `PUT /admin/knowledge-items/{itemId}` | `adminUpdateKnowledgeItemEndpoint()` | PASSED | 0.119 |
| 57 | `PUT /admin/positions/{positionId}` | `adminUpdatePositionEndpoint()` | PASSED | 0.085 |
| 58 | `PUT /admin/positions/{positionId}/jd` | `adminUpsertJdEndpoint()` | PASSED | 0.104 |
| 59 | `PUT /admin/questions/{questionId}` | `adminUpdateQuestionEndpoint()` | PASSED | 0.092 |
| 60 | `PUT /auth/me` | `updateMeEndpoint()` | PASSED | 0.082 |
| 61 | `PUT /auth/me/password` | `changePasswordEndpoint()` | PASSED | 0.242 |

## 说明

- 每个业务接口对应一个独立 `@Test`，`@DisplayName` 与 `docs/openapi.yaml` 的路径+方法一一对应。
- 集成测试使用本地 MySQL `interview_system_test` 库与 `interview.llm.provider=fake`，每个用例注册独立用户并独立构造数据，避免测试间状态污染。
- 管理端删除接口按 `docs/openapi.yaml` 契约返回 `204 No Content`。
