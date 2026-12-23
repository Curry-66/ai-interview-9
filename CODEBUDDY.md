# CODEBUDDY.md — AI 模拟面试与能力提升平台（工程根）

> 任何 AI 会话（CodeBuddy / WorkBuddy / 其他）开工前必读。与项目一 `E:\Web\高校学生成绩管理系统\CODEBUDDY.md` 同一机制。

## 一、这是什么项目

- 锐捷网络 A05「AI模拟面试与能力提升软件」（服创大赛企业命题）+ 课程《Web 开发技术 (Java)》项目二
- **事实源顺序**：`docs/需求基线.md` v1.2（含第 15 节只读证据扩展 + 第 16 节练习计划流程）→ `docs/openapi.yaml`（43 个 HTTP 操作 / 31 条路径）→ `docs/数据库设计.md` v1.4 → `db/schema.sql` + `db/migration/V1`–`V9`
- 口头约定不生效，改动只走文档；三者不一致时以需求基线为准并回来修另外两个

## 二、文档地图

| 文件 | 内容 |
| --- | --- |
| `docs/需求基线.md` | 需求三层口径、用户故事 S01–S16、业务规则 BR1–BR8、状态机 B、AI 兜底 C、幂等 D、排除范围 P、第 15 节只读证据扩展 |
| `docs/openapi.yaml` | 接口契约唯一来源，错误码语义以各接口 responses 为准 |
| `docs/数据库设计.md` | 12 表设计原则（1.1–1.8）与写入流程（4.1–4.6，含 V7 计划打卡） |
| `docs/原型/prototype-v1.html` | 5 屏低保真原型，交互分支引用基线条款号 |
| `docs/同题双样本验证记录.md` | 老师反馈项：切题/偏题双样本、追问原话、历史报告重开、R2 多轮一致性证据 |
| `db/schema.sql` | 建表脚本母本（= Flyway V1__baseline.sql） |

## 三、九步流程进度

需求基线 ✅ → 原型 ✅ → 契约 ✅ → 数据 ✅ → 后端 ✅（最小闭环+管理端+真实 LLM+只读证据接口） → 前端 ✅（七屏，Scoot 黑黄主题+侧栏布局） → 验收 ✅（2026-12-23：70 单元+集成 + smoke-api 101 + smoke-pages 53 ×2 + smoke-ui dev/单 jar + consistency-check 23 + contract-check 契约互查 + tips-swipe 全绿）

> 视觉规范见 `docs/风格规范-Scoot.md`；LLM 切换见 `interview.llm.provider`（fake/deepseek）

## 四、技术栈锁定

Java 17（`JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-17.0.20.101-hotspot`，勿漂移）+ Spring Boot 3.3.5 + MyBatis-Plus 3.5.7 + Flyway + MySQL 8（库 `interview_system`）/ Maven 在 `E:\maven\apache-maven-3.9.16\`。前端：Vue 3.5 + Vite 5 + Element Plus（`interview-frontend/`，dev 端口 5174，proxy → 8081；不引 Pinia，会话存 localStorage/sessionStorage——项目一同款）。

## 五、领域红线（后端细则见 `interview-backend/CODEBUDDY.md`）

1. 登录墙：除 register/login 外全部业务接口要凭据；身份只从凭据解析
2. 幂等不靠应用层记忆：answerToken UNIQUE、report.session_id UNIQUE
3. LLM 是参考引擎不是裁决者：先查库再调用，无证据不出分
4. 未作答 ≠ 答错：计分分母只含 ANSWERED
5. 历史不可变：题目/知识条目快照，管理端只影响未来
6. 报错必须具体到「哪道题、哪一轮」（ApiError.details）
7. 时间只认服务端时钟
