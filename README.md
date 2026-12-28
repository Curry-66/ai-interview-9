# MOCK · AI 模拟面试与能力提升平台

> AI 驱动的岗位模拟面试与能力提升平台：多轮追问、有证据的逐题评分、结构化复盘报告与成长曲线。Java 17 + Spring Boot 3.3.5 + Vue 3.5 + MySQL 8，接入 DeepSeek；未作答不计分，LLM 缺证据不出分。

## 项目简介

面向求职者「缺乏真实面试反馈」的痛点，以目标岗位为维度组织题库（技术 / 项目 / 场景 / 行为四类题型），面试中基于作答动态生成追问，结束后由大模型逐题评分（0-10 分且必带评语）并生成结构化复盘报告，与岗位知识库联动给出学习指引。

**核心设计原则**：

- **评分公平**（BR3）：未作答 ≠ 答错——分母只含已作答题目，LLM 漏报由服务端归一化强制兜底，绝不虚构分数
- **LLM 是参考引擎**：先查库再调用，评分缺证据（评语）即判生成失败（BR6/C2），可用性探测降级（C4）
- **幂等靠数据库**：answer_token UNIQUE（D1）、report.session_id UNIQUE（D3）、防双击时间窗（D4）
- **历史不可变**：题目快照进 question_item，管理端编辑只影响未来
- **按需组卷**：开场可选标准 5 题 / 快速 3 题 / 压力面（难题优先）；错题本可按错题分类一键「专项加练」（同类题型 1–5 题）
- **第二条业务流程**：报告最弱两个维度自动生成练习计划，任务累计打卡三次完成（同一天可连续打卡，V8），全部完成自动结案（V7）
- **后端工程化**：关键写操作 `@Transactional`（LLM 调用前先提交答案/PENDING 短事务）、列表可选分页、审计日志旁路记录、岗位与知识库 Caffeine 只读缓存（写入即失效）；真实并发测试覆盖答案幂等与报告唯一行，真实模型非数字总分由已作答逐题分回算并标明来源
- **第九组后续改进（P1–P4）**：岗位能力标注与定制卷匿名盲评；同能力陌生变式题复答与共用评分要点；跨轮改口作废链、追问同轮重试与报告轮次/kbRefs 证据；知识检索按岗位/分类硬过滤并做 IDF 加权与同义召回
- **Provider 可切换**：`fake`（离线确定性）/ `deepseek`（OpenAI 兼容）按配置热切，自动化验收不依赖外部服务

## 技术栈

| 层 | 技术 |
|---|---|
| 后端 | Java 17 · Spring Boot 3.3.5 · MyBatis-Plus 3.5.7 · Flyway 10 |
| 前端 | Vue 3.5 · Vite 5 · Element Plus（Scoot 黑黄主题） |
| 数据库 | MySQL 8（库 `interview_system`，迁移 V1–V16） |
| 大模型 | DeepSeek `deepseek-chat`（OpenAI 兼容协议，json_object 结构化输出） |
| 部署 | 前端产物内嵌后端 → 单可执行 jar，SPA 回退控制器 |

## 快速启动

前置：JDK 17、Maven、Node.js 18+、MySQL 8（本地 root，或自行改 datasource）。

### 开发模式（前后端分离）

```bash
# 1. 后端（8081；DeepSeek key 只走环境变量，不落仓库）
cd interview-backend
DEEPSEEK_API_KEY=sk-你的key mvn spring-boot:run

# 2. 前端（5174，proxy → 8081）
cd interview-frontend
npm install
npm run dev
```

### 生产模式（单 jar）

```bash
node scripts/deploy.mjs        # 一键：npm build → 拷入 static → mvn package
DEEPSEEK_API_KEY=sk-你的key java -jar interview-backend/target/interview-backend-0.1.0.jar
# 访问 http://localhost:8081
```

> 本地想先跑通全流程而无 key：`interview.llm.provider` 改回 `fake`，零外部依赖。

## 验收冒烟

```bash
# 需后端 8081 + 前端 5174 均已启动
node smoke/contract-check.mjs # 运行时 /v3/api-docs 与 openapi.yaml 的 71 操作互查
node smoke/smoke-api.mjs     # 123 断言：注册登录/改密注销/抽题/追问/评分/幂等/异常码/证据包/一致性/模式/专项加练/计划打卡/导出/审计/分页
node smoke/smoke-ui.mjs      # 5 步 UI 流：注册→岗位→选模式→答题→结束→报告页
node smoke/smoke-pages.mjs   # 57 断言：全站布局/无右栏铺满/表格对齐/模式弹层/计划页打卡/移动端无溢出/管理端
node smoke/llm-probe.mjs     # 真实 DeepSeek 追问探针
node smoke/llm-full.mjs      # 真实 LLM 全链路演练
node smoke/consistency-check.mjs # 23 断言：同题双样本/追问原话/历史重开/多轮趋势
node smoke/group9-evidence.mjs   # P1–P4 真实运行证据（26 条断言），输出 docs/evidence/group9/
node smoke/tips-swipe.mjs    # 小贴士拖拽/点击/右滑切换
```

## 目录结构

```
├── docs/                  # 需求基线 / openapi 契约 / 数据库设计 / 原型 / 部署说明 / 风格规范
├── db/schema.sql          # 建表脚本母本（= Flyway V1）
├── interview-backend/
│   └── src/main/java/com/interview/
│       ├── common/        # ApiError 统一错误体 / BizException / 鉴权拦截器
│       ├── config/        # 业务参数收口 / SPA 回退
│       ├── auth|position|session|growth|admin|plan|review|paper|jd|competency|audit/
│       ├── llm/           # LlmClient 接口 + fake/deepseek 双 Provider
│       ├── entity/ mapper/
│       └── resources/db/migration/   # V1 基线 … V12 JD 组卷 / V13–V14 能力标注 / V15 证据与检索 / V16 知识分类校正
├── interview-frontend/    # Vue 3 多屏（含迁移复答、管理端能力盲评、报告轮次证据链）
├── smoke/                 # API 123 + 页面巡检 57 + UI 5 步 + 双样本 23 + 契约 71 + 第九组证据 26
└── scripts/deploy.mjs     # 一键生产打包
```

## 测试

```bash
cd interview-backend
mvn test     # 159 用例全通过，其中 ApiEndpointCoverageTest 71 条 = 71 个业务接口逐条 JUnit/MockMvc 通过证据
             # 其余 88 条：CompetencyFlow 10 / KnowledgeRetriever 5 / ConcurrencyFlow 2 / SessionService 14 / Auth 13 / Admin 11 / Plan 9 / SessionMode 8 / TokenStore 6 / ReportExport 4 / Growth 3 / FullFlow 集成 3
             # 同时生成 target/site/jacoco/index.html 与 jacoco.xml（指令 84.24% / 行 86.66% / 方法 86.01%）
             # 覆盖 BR2 抽题与模式组卷 / BR3 归一化 / BR6 证据校验 / D1·D3·D4 幂等与真实并发 / B2 状态机 / 计划打卡 / SM-2 复习 / 自建套卷 / JD 加权组卷 / P1–P4 能力盲评、迁移复答、改口证据与同义检索
```

接口级通过证据（逐条接口 → JUnit 方法 → 状态 → 耗时，附原始 Surefire XML 与 JaCoCo 报告）：
`docs/evidence/endpoint-coverage.md`、`docs/evidence/endpoint-coverage.json`、`docs/evidence/junit/`、`docs/evidence/jacoco/`。

## 更多文档

- 领域规则与用户故事：`docs/需求基线.md`（事实源，最高优先级）
- 接口契约：`docs/openapi.yaml`
- 部署细节与验收记录：`docs/部署说明.md`
- 前端视觉规范：`docs/风格规范-Scoot.md`
- 第九组后续改进 P1–P4 的实现、实测与复现：`docs/第九组后续改进验证记录.md`
