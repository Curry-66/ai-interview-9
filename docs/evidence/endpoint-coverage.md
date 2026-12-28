# 接口级 JUnit 通过证据（43 个业务接口）

生成时间：2026-12-28T11:21:32.781Z

- 执行命令：`mvn -f interview-backend/pom.xml test`
- JUnit 总数：**159**，通过 **159**，失败 **0**
- 接口级独立用例：**71 / 71 全部 PASSED**
- 测试类：`interview-backend/src/test/java/com/interview/it/ApiEndpointCoverageTest.java`
- 原始 Surefire XML：`docs/evidence/junit/`（逐条 testcase 含 status / time）
- JaCoCo：`docs/evidence/jacoco/index.html`（覆盖率指令 84.24%、行 86.66%、方法 86.01%）

| # | 接口 (METHOD /path) | JUnit @Test 方法 | 结果 | 耗时(s) |
|---|---|---|---|---|
| 1 | `DELETE /admin/knowledge-items/{itemId}` | `adminDeleteKnowledgeItemEndpoint()` | PASSED | 0.093 |
| 2 | `DELETE /admin/questions/{questionId}` | `adminDeleteQuestionEndpoint()` | PASSED | 0.096 |
| 3 | `DELETE /me/favorites/{questionId}` | `favoriteRemoveEndpoint()` | PASSED | 0.080 |
| 4 | `DELETE /me/papers/{paperId}` | `paperDeleteEndpoint()` | PASSED | 0.085 |
| 5 | `DELETE /me/plans/{planId}` | `archivePlanEndpoint()` | PASSED | 0.456 |
| 6 | `DELETE /sessions` | `clearSessionsEndpoint()` | PASSED | 0.106 |
| 7 | `DELETE /sessions/{sessionId}` | `deleteSessionEndpoint()` | PASSED | 0.103 |
| 8 | `GET /admin/knowledge-items` | `adminKnowledgeItemsEndpoint()` | PASSED | 0.072 |
| 9 | `GET /admin/positions` | `adminPositionsEndpoint()` | PASSED | 0.069 |
| 10 | `GET /admin/positions/{positionId}/blind-review` | `adminBlindPaperEndpoint()` | PASSED | 0.076 |
| 11 | `GET /admin/positions/{positionId}/blind-review/records` | `adminBlindRecordsEndpoint()` | PASSED | 0.094 |
| 12 | `GET /admin/positions/{positionId}/competencies` | `adminCompetenciesEndpoint()` | PASSED | 0.070 |
| 13 | `GET /admin/positions/{positionId}/jd` | `adminGetJdEndpoint()` | PASSED | 0.130 |
| 14 | `GET /admin/positions/{positionId}/jd/match-preview` | `adminJdPreviewEndpoint()` | PASSED | 0.112 |
| 15 | `GET /admin/questions` | `adminQuestionsEndpoint()` | PASSED | 0.084 |
| 16 | `GET /admin/stats` | `adminStatsEndpoint()` | PASSED | 0.124 |
| 17 | `GET /auth/me` | `getMeEndpoint()` | PASSED | 0.066 |
| 18 | `GET /me/answer-comparisons` | `getComparisonsEndpoint()` | PASSED | 0.073 |
| 19 | `GET /me/audit-log` | `auditLogEndpoint()` | PASSED | 0.526 |
| 20 | `GET /me/consistency` | `consistencyEndpoint()` | PASSED | 0.451 |
| 21 | `GET /me/favorites` | `favoritesListEndpoint()` | PASSED | 0.076 |
| 22 | `GET /me/growth` | `growthEndpoint()` | PASSED | 0.481 |
| 23 | `GET /me/papers` | `papersListEndpoint()` | PASSED | 0.065 |
| 24 | `GET /me/papers/{paperId}` | `paperDetailEndpoint()` | PASSED | 0.112 |
| 25 | `GET /me/plans` | `listPlansEndpoint()` | PASSED | 0.461 |
| 26 | `GET /me/plans/{planId}` | `planDetailEndpoint()` | PASSED | 0.433 |
| 27 | `GET /me/plans/stats` | `planStatsEndpoint()` | PASSED | 0.941 |
| 28 | `GET /me/quota` | `quotaEndpoint()` | PASSED | 0.073 |
| 29 | `GET /me/review-queue` | `reviewQueueListEndpoint()` | PASSED | 0.085 |
| 30 | `GET /me/weaknesses` | `weaknessesEndpoint()` | PASSED | 0.467 |
| 31 | `GET /positions` | `listPositionsEndpoint()` | PASSED | 0.586 |
| 32 | `GET /positions/{positionId}/jd` | `publicJdEndpoint()` | PASSED | 0.178 |
| 33 | `GET /positions/{positionId}/questions` | `positionQuestionsEndpoint()` | PASSED | 0.063 |
| 34 | `GET /positions/{positionId}/variants` | `publicVariantsEndpoint()` | PASSED | 0.084 |
| 35 | `GET /sessions` | `historyEndpoint()` | PASSED | 0.544 |
| 36 | `GET /sessions/{sessionId}` | `sessionDetailEndpoint()` | PASSED | 0.430 |
| 37 | `GET /sessions/{sessionId}/evidence` | `evidenceEndpoint()` | PASSED | 0.502 |
| 38 | `GET /sessions/{sessionId}/questions/{itemId}/follow-up/stream` | `followUpStreamEndpoint()` | PASSED | 0.441 |
| 39 | `GET /sessions/{sessionId}/report` | `getReportEndpoint()` | PASSED | 0.471 |
| 40 | `GET /sessions/{sessionId}/report/export` | `exportReportEndpoint()` | PASSED | 0.488 |
| 41 | `POST /admin/knowledge-items` | `adminCreateKnowledgeItemEndpoint()` | PASSED | 0.078 |
| 42 | `POST /admin/positions` | `adminCreatePositionEndpoint()` | PASSED | 0.067 |
| 43 | `POST /admin/positions/{positionId}/blind-review` | `adminBlindSubmitEndpoint()` | PASSED | 0.119 |
| 44 | `POST /admin/questions` | `adminCreateQuestionEndpoint()` | PASSED | 0.076 |
| 45 | `POST /auth/deactivate` | `deactivateEndpoint()` | PASSED | 0.095 |
| 46 | `POST /auth/login` | `loginEndpoint()` | PASSED | 0.120 |
| 47 | `POST /auth/logout` | `logoutEndpoint()` | PASSED | 0.072 |
| 48 | `POST /auth/register` | `registerEndpoint()` | PASSED | 0.120 |
| 49 | `POST /me/answer-comparisons` | `saveComparisonEndpoint()` | PASSED | 0.130 |
| 50 | `POST /me/answer-comparisons/{id}/review` | `reviewComparisonEndpoint()` | PASSED | 0.092 |
| 51 | `POST /me/favorites` | `favoriteAddEndpoint()` | PASSED | 0.084 |
| 52 | `POST /me/papers` | `paperCreateEndpoint()` | PASSED | 0.079 |
| 53 | `POST /me/papers/{paperId}/sessions` | `paperStartSessionEndpoint()` | PASSED | 0.096 |
| 54 | `POST /me/plans` | `createPlanEndpoint()` | PASSED | 0.441 |
| 55 | `POST /me/plans/{planId}/check-in` | `planCheckinEndpoint()` | PASSED | 0.457 |
| 56 | `POST /me/review-queue/{id}/defer` | `reviewQueueDeferEndpoint()` | PASSED | 0.084 |
| 57 | `POST /me/review-queue/{id}/drill` | `reviewQueueDrillEndpoint()` | PASSED | 0.103 |
| 58 | `POST /me/review-queue/{id}/master` | `reviewQueueMasterEndpoint()` | PASSED | 0.105 |
| 59 | `POST /me/review-queue/from-weaknesses` | `reviewQueueImportEndpoint()` | PASSED | 0.471 |
| 60 | `POST /sessions` | `createSessionEndpoint()` | PASSED | 0.083 |
| 61 | `POST /sessions/{sessionId}/answers` | `submitAnswerEndpoint()` | PASSED | 0.106 |
| 62 | `POST /sessions/{sessionId}/finish` | `finishSessionEndpoint()` | PASSED | 0.100 |
| 63 | `POST /sessions/{sessionId}/questions/{itemId}/follow-up/retry` | `retryFollowUpEndpoint()` | PASSED | 0.427 |
| 64 | `POST /sessions/{sessionId}/report` | `generateReportEndpoint()` | PASSED | 0.431 |
| 65 | `PUT /admin/knowledge-items/{itemId}` | `adminUpdateKnowledgeItemEndpoint()` | PASSED | 0.132 |
| 66 | `PUT /admin/positions/{positionId}` | `adminUpdatePositionEndpoint()` | PASSED | 0.085 |
| 67 | `PUT /admin/positions/{positionId}/competencies` | `adminSaveCompetenciesEndpoint()` | PASSED | 0.101 |
| 68 | `PUT /admin/positions/{positionId}/jd` | `adminUpsertJdEndpoint()` | PASSED | 0.099 |
| 69 | `PUT /admin/questions/{questionId}` | `adminUpdateQuestionEndpoint()` | PASSED | 0.095 |
| 70 | `PUT /auth/me` | `updateMeEndpoint()` | PASSED | 0.079 |
| 71 | `PUT /auth/me/password` | `changePasswordEndpoint()` | PASSED | 0.249 |

## 说明

- 每个业务接口对应一个独立 `@Test`，`@DisplayName` 与 `docs/openapi.yaml` 的路径+方法一一对应。
- 集成测试使用本地 MySQL `interview_system_test` 库与 `interview.llm.provider=fake`，每个用例注册独立用户并独立构造数据，避免测试间状态污染。
- 管理端删除接口按 `docs/openapi.yaml` 契约返回 `204 No Content`。
