# CODEBUDDY.md — interview-backend 后端须知

> 读写本工程任何代码前必读。根目录 `CODEBUDDY.md` 仍是总纲，本文件是后端实现细则。

## 一、技术栈（锁死，不讨论替换）

- Java 17 + Spring Boot 3.3.5（parent 已锁）
- MyBatis-Plus 3.5.7（`mybatis-plus-spring-boot3-starter`）；分页拦截器已配置
- Flyway 10（V1 基线 … V9 登录态落库；schema.sql 是母本，改表先改设计文档再生成 Vn，**禁止改已应用的 Vn**）
- spring-security-crypto 仅用 BCryptPasswordEncoder（无 security 过滤链，鉴权走 AuthInterceptor）
- 端口 8081；MySQL 本地 root，库 `interview_system`（URL 带 `createDatabaseIfNotExist=true`）

## 二、结构与约定

```
com.interview
├── common/     ApiError（{code,message,details[]}）/ BizException / GlobalExceptionHandler
│             TokenStore（V9 落库）/ HousekeepingTasks（每日清理过期 token 与 90 天前审计）
│               AuthInterceptor（登录墙+/admin/** 角色拦截）/ TokenStore（内存 UUID，24h）/ LoginContext
├── config/     WebConfig（拦截器注册）/ DataInitializer（种子管理员 admin@interview.local/admin123）
│               InterviewProperties（限额/恢复窗/题数/追问上限，禁止散落硬编码）
├── auth/       register / login（IP+邮箱 5 次/分钟限流 429）/ logout / me
│             LoginRateLimiter（纯内存滑动窗口）
├── position/   GET /positions（aiAvailable=C4 健康检查）
├── session/    全部实现：create（D4/限额/抽题快照）/ answers（D1/D2/D5 幂等链）/
│               follow-up stream（SSE）+ retry（C1）/ finish（B2）/ report（D3 互斥+C3 重试）/
│               history+detail（B1 懒判定）
├── growth/     curve（BR7 按岗位分线）
├── admin/      岗位/题库/知识库 CRUD（软删 deleted=自身id，KB-编号自动生成）
├── llm/        LlmClient 接口 + FakeLlmClient（provider=fake 默认）/ DeepSeekLlmClient（provider=deepseek，OpenAI 兼容，json_object 输出）
│               ReportRequest.knowledge = 岗位知识库引用池（RAG）：报告 kbRefs/plan.kbRef 只能从这里选，
│               SessionService.sanitizeKbRefs 硬过滤池外编号；追问 retrieveKb 按字符二元组重合度取 top-2 语料
├── plan/       第二条业务流程：练习计划生成 / 打卡（V8 起同日可连打）/ 统计（V7）
├── audit/      审计日志旁路写入 + 只读查询
├── session/    ReportAsyncRunner（@Async 报告执行器）
├── entity/     13 表实体（与 docs/数据库设计.md 逐字段对应）
└── mapper/     13 个 BaseMapper
```

- 统一错误体 `{code, message, details[]}`；业务失败一律抛 `BizException`（自带 HTTP 状态与错误码），错误码语义以 `openapi.yaml` 各 responses 为准
- 当前登录人从 `LoginContext.get()` 取，**任何 Controller/Service 不得读取请求体中的 userId/role**
- 多表写操作（会话创建/定稿/报告/删除、计划生成与打卡、管理端 CRUD）统一 `@Transactional`；审计用 `@Autowired(required=false)` 旁路注入，写失败不回滚业务
- 只读缓存：`positions` / `knowledgeItems` 走 Caffeine（60s）；管理端任何题目/知识/岗位写操作都要 `@CacheEvict`，否则岗位列表里的 questionCount/kbCount 会读旧值（2026-12-21 已踩坑并修复）
- 列表接口兼容：不传 `page/size` 返回数组，传了返回 `{records,total,page,size}`；单测直接构造 Service 时不走 AOP/缓存代理

## 三、七条领域红线（违反即返工）

1. **幂等靠数据库不靠内存**：答案提交的 `answer_token` UNIQUE（D1）；报告生成的 `report.session_id` UNIQUE（D3）。任何 LLM 写操作先查库（qa_round.follow_up_state / report.status），查到直接返回
2. **提交即定稿**（BR4）：USER 轮写入后不可改；首次提交 = 同一事务写 USER 轮 + PENDING 追问轮 + 题目行 ANSWERED + 会话 last_active_at/version
3. **LLM 是参考引擎**（C1–C5）：超时重试 1 次上限；评分 JSON 无证据（缺评语/kbRefs）按 C2 记评估失败，**绝不造分数**；LLM 不可用 → 新会话 503，进行中会话暂停可恢复
4. **未作答 ≠ 答错**（BR3）：UNANSWERED 无分数记录、不进分母；报告分母 = ANSWERED 数
5. **历史不可变**：question_item 持题目快照（1.2）；report.payload 生成后只读，FAILED 重试仅 UPDATE status/payload 同一行；管理端编辑/删除只影响未来
6. **B1 懒判定不变**：会话 ABANDONED 仍在读入口收割；定时任务（@Scheduled）只做清理——过期 token、90 天前审计日志，不碰业务状态
7. **乐观锁防覆盖**（D5）：会话与题目行 version；终态迁移/定稿 UPDATE 带 version 条件，影响行数 0 → 409 VERSION_CONFLICT

## 四、已知语义要点（2026-11-24 增量沉淀）

- **定稿在「轮次」级，不在题目级**（BR4 实施修正）：题目最后一轮是 USER = 闭环不可再答；最后一轮是 INTERVIEWER = 追问待答；`question_item.status=ANSWERED` 只表示「已有至少一轮作答」（报告分母依据），不代表追问链结束
- **主问也是一轮**：seq 0 = INTERVIEWER 主问，会话创建时随题单一起落库
- **答案提交顺序约束**：只能答最早的未闭环题（ANSWER_ORDER_INVALID）
- **报告异步生成**（2026-12-23）：POST /report 同步段在独立事务里做 D3 建行/分流，**事务提交后**才经 ReportAsyncRunner（reportExecutor 线程池）执行 LLM——事务未提交就触发会让异步线程读不到行、报告永远 GENERATING（已踩坑修复）；异常行留 FAILED，重试 UPDATE 同一行
- **幂等重放重建**（D1）：同 token 重放返回「首次提交时刻」的结果（追问状态/下一题指针按当下库态推演）；AnswerResult.replay=true 时控制器返回 200，首次提交 201
- **时间精度纪律**：定稿时间写入前截断到秒（MySQL DATETIME 对小数秒四舍五入，不截断会导致重放比对差 1 秒）
- 待办：真实 Provider 接入时补 SSE 异步路径的实测（Fake 同步态下 SSE 只覆盖 READY/FAILED 事件）。~~PathVariable 类型不匹配 500~~（已修：GlobalExceptionHandler 有 MethodArgumentTypeMismatch / HttpMessageNotReadable / NoResourceFound / MethodNotSupported 四个 handler，实测 `/sessions/abc` 返回 400）

## 五、下一增量清单（按序）

1. ~~前端骨架~~ ✅（2026-11-24，`interview-frontend/`，Vue 3 + Vite 5174 端口 proxy→8081，七屏全通浏览器冒烟）
2. ~~验收固化~~ ✅（2026-12-16，`smoke/smoke-api.mjs` 49 断言全过 + `smoke/smoke-ui.mjs` 5 步 UI 流全过；新增 R1 证据包 / R2 一致性只读接口；回归前先起服务再跑两个脚本）
3. ~~LLM 真实 Provider~~ ✅（2026-11-30，DeepSeek 定案：`DeepSeekLlmClient` OpenAI 兼容协议 + json_object 输出；`@ConditionalOnProperty` 按 yml `interview.llm.provider` 切 fake/deepseek；doGenerate 新增 BR3 归一化：perQuestion 强制覆盖全部题目，未作答/缺失行 score=null 绝不造分；回归 39/39 + UI 冒烟过）
4. 小优化待办：~~favicon 404~~（已修，public/favicon.svg）；~~PathVariable 类型不匹配 500 → 400 handler~~（已修，见「四、已知语义要点」待办说明）
5. ~~RAG 知识库引用~~ ✅（2026-12-02，报告引用池 + 追问检索 + 池外编号硬过滤；实测 kbRefs 全部落在岗位池内）
   注意：`evaluateAnswer` 目前无调用方（评分只走报告路径）；岗位知识库若超过约 50 条需升级为向量/BM25 top-k 检索
6. ~~第二条业务流程与后端工程增强~~ ✅（2026-12-21，V7 三表 + 审计表；6 个计划接口 + 报告导出；事务/分页/缓存；单元 64 + API 99 + 页面 53 全绿）

## 六、2026-12-23 工程增强二期

- V9 `auth_token`：token 落库，重启不掉线；resolve 每次从库读用户快照（改显示名即时生效，不再有 refreshDisplayName）
- LoginRateLimiter：register/login 同一 IP+邮箱 5 次/分钟，429 TOO_MANY_ATTEMPTS，成功清零
- 报告异步化：ReportAsyncRunner + reportExecutor 线程池；同步段 TransactionTemplate 独立事务，提交后触发
- /actuator/health（只给 UP/DOWN）；HousekeepingTasks 每日 03:30 清理
- springdoc /v3/api-docs；`smoke/contract-check.mjs` 与 openapi.yaml 43 操作互查
- 集成测试：`interview.it.FullFlowIntegrationTest` 走本地 MySQL `interview_system_test`（Flyway 全量迁移 + FakeLLM），覆盖全链路 / token 落库 / 限流
- 知识库引用池：超 8 条按二元组重合度 top-8，prompt 长度可控
