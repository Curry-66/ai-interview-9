# Sprint 计划与完成记录

> 作用：补齐老师要求的「目标、分工、依赖、验收结果」，且只写仓库里能核验的事实。
> 最近复核：2026-12-28

## 0. 分工口径（先说清楚）

- 项目名义团队 5 人，但本仓库可核验的实际开发者只有**杜彬**一人；不编写其他成员名字或虚构贡献。
- 下表按**角色**拆工作，角色承担者均为杜彬：产品/需求、后端、前端、测试、文档与发布。
- WorkBuddy / CodeBuddy 是工具辅助，不作为项目成员计入分工；提交作者统一为 `Curry-66 <3529887917@qq.com>`。
- Sprint 边界按**提交时间与任务状态回填**，不伪造每日站会、工时或历史会议记录。

---

## Sprint 1：工程初始化与基线入库

| 项 | 内容 |
|---|---|
| 周期 | 2026-12-07（仓库首次入库） |
| 目标 | 把需求、契约、数据、前后端骨架落成可运行仓库 |
| 分工 | 产品/需求：杜彬（冻结需求基线、用户故事、业务规则）；后端：杜彬（Spring Boot + MyBatis-Plus + Flyway + 登录墙 + 统一错误体）；前端：杜彬（Vue 3 + Element Plus）；测试/文档：杜彬（README、原型、契约） |
| 依赖 | JDK 17、Maven 3.9.16、MySQL 8、Node/Vite；LLM 与 ASR 先留 Provider/浏览器方案 |
| 验收结果 | `f46f1fc`、`0d3c9b5` 入库；`a6630c4` 移除 README 中赛题/课程背景；仓库可启动 |

**完成项**：需求基线、openapi 契约、数据库设计、原型、后端主链路、前端七屏、单 jar 部署雏形。

---

## Sprint 2：创新性材料与发布前测试

| 项 | 内容 |
|---|---|
| 周期 | 2026-12-14 |
| 目标 | 把“创新”和“完整”从口号变成具名对照 + 实跑证据 |
| 分工 | 产品/文档：杜彬（竞品公开资料核对、边界声明）；测试：杜彬（单元 13、API 39、UI 5 步、LLM 探针） |
| 依赖 | 竞品公开官网/帮助文档；本地 MySQL；`DEEPSEEK_API_KEY` 环境变量 |
| 验收结果 | `ab31ab7` 同类产品对照；`3a3e7be` 发布前测试记录与 UI 截图；当时 API 冒烟 39/39 通过 |

**完成项**：`docs/同类产品对照.md`、`docs/发布前测试记录.md`、`docs/evidence/ui-1…ui-5.png`。

---

## Sprint 3：难度/实用性材料与技术债清理

| 项 | 内容 |
|---|---|
| 周期 | 2026-12-16 上午 |
| 目标 | 补难度与实用性举证，清掉会影响交付的技术债 |
| 分工 | 后端：杜彬（400 handler 核对、死代码清理、单 jar 重打包）；前端：杜彬（设计 token 收敛，登录页定稿视觉不动）；文档/测试：杜彬（入口流程截图、难点验证、实用性说明） |
| 依赖 | 既有 39 断言 API 冒烟、UI 五步流、截图采集脚本 |
| 验收结果 | `245d3c0`、`29ec41f`、`6985b7d`、`4b89449`、`cf34aeb`、`0afb25c` 完成；171 处 hex 替换；新入口 `index-BAR1T75o.js`；API 39/39 仍通过 |

**完成项**：`docs/技术难点验证.md`、`docs/实用性增量说明.md`、`docs/evidence/ev-1…ev-7.png`、设计 token、单 jar 更新。

---

## Sprint 4：老师反馈闭环

| 项 | 内容 |
|---|---|
| 周期 | 2026-12-16 下午 |
| 目标 | 补“追问原话 / 历史报告复核 / 多轮一致性”三项缺口，并把评分材料串成证据链 |
| 分工 | 产品/需求：杜彬（R1/R2 验收口径写入需求基线与 openapi）；后端：杜彬（证据包、一致性服务与控制器，只读不改库）；测试：杜彬（API 新增 10 断言、双样本 23 断言）；文档：杜彬（材料索引、待办、Sprint 记录） |
| 依赖 | 既有 49 断言 API 冒烟、真实 DeepSeek 链路、Git 提交历史 |
| 验收结果 | `ffb48a7` 新接口；`7da533b` 计数校准；`6469f89` 双样本证据；49 API + 23 双样本断言全绿；双样本得分 `3 → 1`、趋势 `DOWN` |

**完成项**：

- `GET /sessions/{sessionId}/evidence`：历史证据包。
- `GET /me/consistency?positionId=&questionId=`：同题多轮趋势。
- `docs/同题双样本验证记录.md` 与 `docs/evidence/consistency-check.json`。
- `docs/提交材料索引.md`、`docs/产品待办列表.md`、本文。

---

## Sprint 5：小贴士验证与最终回归（按当前定稿状态完成）

| 项 | 内容 |
|---|---|
| 周期 | 2026-12-16 14:09–14:12 |
| 目标 | 关掉 #12 与 #35：验证小贴士手势、跑全量回归并同步 |
| 分工 | 前端/测试：杜彬（确认拖拽实现已在仓库与单 jar，补 `smoke/tips-swipe.mjs`）；测试/发布：杜彬（API、UI、单 jar UI、双样本、最终同步） |
| 依赖 | 前端 5174 + 后端 8081 已启动；Sprint 4 材料已固定 |
| 验收结果 | 13 单元 + 49 API + dev UI 5 步 + 单 jar UI 5 步 + 23 双样本 + 小贴士拖拽全绿；`smoke/tips-swipe.mjs` 输出 `TIPS-SWIPE-OK` |

**后续状态**：`#34 登录页最终优化` 已于 2026-12-21 上午随渐变/遮罩左移关闭；若后续再改视觉，需做增量回归，不覆盖本次结论。

---

## Sprint 6：流程扩展与测试补齐（2026-12-21）

| 项 | 内容 |
|---|---|
| 日期 | 2026-12-21 |
| 目标 | 登录页渐变左移；四页面删右栏铺满；成长页表格铺满且操作靠右；补齐测试；新增开场模式与专项加练 |
| 分工 | 产品：用户选流程方向（专项加练 + 开场选模式）；后端：模式组卷/专项分类/V6 迁移/弱题带岗位 id；前端：模式弹层/错题专项按钮/历史模式标签；测试：53 单元 + 82 API + 41 页面巡检 + UI 5 步 + 双样本 23 + 拖拽 |
| 依赖 | 用户 5 条诉求与选项确认；V1–V5 已应用（新增 V6 不改旧迁移） |
| 验收结果 | `mvn test` 53/53；`smoke-api` 82/82；`smoke-pages` 41/41；`smoke-ui` dev 与单 jar 均通过；`consistency-check` 23/23；`tips-swipe` 通过 |

---

## Sprint 7：后端加深与第二条业务流程（2026-12-21 下午）

| 项 | 内容 |
|---|---|
| 日期 | 2026-12-21 |
| 目标 | 回应老师「前端比后端重、接口数量不多、业务流程只有一条」：新增有独立资源的业务流程，并补后端工程能力 |
| 分工 | 产品：用户选「标准包」（练习计划与打卡 + 工程增强 + 报告导出）；后端：V7 三表+审计表、6 个计划接口、导出接口、事务/分页/缓存/审计；前端：`/plans` 页、报告导出按钮、侧栏入口；测试：11 个新单测、API 17 条新断言、页面 12 条新断言 |
| 依赖 | Sprint 6 已上线；V6 已应用，新增 V7 不改旧迁移；Caffeine 新依赖 |
| 验收结果 | 接口 35→43（31 路径）；`mvn test` 64/64；`smoke-api` 99/99；`smoke-pages` 53/53（dev 与单 jar）；`smoke-ui` dev/单 jar 通过；`consistency-check` 23/23；`tips-swipe` 通过 |

---

## Sprint 8：后端工程增强二期（2026-12-23）

**目标**：不改业务语义，补登录态持久化、安全防护、异步化与可观测性（用户拍板「都做」）。

| 项 | 结果 |
|---|---|
| V9 登录态落库 | ✅ 重启不掉线；resolve 读库取最新快照 |
| 登录限流 | ✅ IP+邮箱 5 次/分钟 → 429 TOO_MANY_ATTEMPTS |
| 报告异步化 | ✅ 同步段独立事务、提交后触发（踩坑：事务内触发导致异步线程读不到行，已修复并复测） |
| Actuator + 定时清理 | ✅ /actuator/health；每日 03:30 清过期 token 与 90 天前审计 |
| 知识库检索 | ✅ 引用池超 8 条按二元组重合度 top-8 |
| springdoc | ✅ /v3/api-docs + contract-check 契约互查 43 操作 |
| 集成测试 | ✅ 3 条（全链路 / token 落库 / 限流），本地 interview_system_test 库 |

**回归**：70 单元+集成 / smoke-api 101 / smoke-pages 53×2 / smoke-ui dev+jar / consistency 23（真实 DeepSeek）/ tips-swipe / contract-check 全绿。

## Sprint 9（2026-12-23 晚）：三条新业务流程 + 61 接口证据

| 项 | 内容 |
|---|---|
| 目标 | 用户从候选中选定「错题复习队列 + 收藏夹与自建套卷 + JD 匹配定制组卷」，每条都含新表、新接口与 JUnit 通过证据 |
| 依赖 | 复用现有 D4 去重、题单快照、审计旁路、springdoc 契约互查与 JaCoCo 证据管线 |
| 验收 | V10–V12 迁移不改旧脚本；61 接口 JUnit 证据 + 61 契约互查 + 123 API + 57 页面 ×2 + 双套 UI 全绿 |

| 交付 | 状态 |
|---|---|
| V10 `review_queue` + 5 接口 + 「复习队列」页 | ✅ 弱题一键入队、SM-2 掌握/延后、到期转专项加练 |
| V11 收藏/套卷三表 + 8 接口 + 「我的套卷」页 | ✅ 错题本收藏、固定题序组卷、PAPER 模式开练 |
| V12 `position_jd` / `position_keyword` + 4 接口 + 管理端 JD 面板 | ✅ 词典×词频提取、加权命中预览、JD_MATCH 组卷、练习者仅见摘要 |
| 61 接口通过证据 | ✅ `ApiEndpointCoverageTest` 61 条 + Surefire XML + JaCoCo 归档 |

**回归**：131 JUnit（61 接口证据）/ contract-check 61 / smoke-api 123 / smoke-pages 57×2 / smoke-ui dev+jar / consistency 23 / tips-swipe 全绿。

## Sprint 10（2026-12-28 晚）：按五维评分做收口，不新增无证据的功能面

**目标**：把已实现的 P1–P4 转成评分能直接核验的材料，并补单 jar、双评界面、迁移复答入口、真实并发与模型容错四个完整度缺口。

**可核验分工（据实记录）**：

- 本仓库全部提交作者仍为 `Curry-66 <3529887917@qq.com>`（杜彬）；本轮新增的代码、测试、文档与提交均由该仓库账号完成。
- 仓库没有其他成员的独立提交、分支或评审记录，因此本记录**不虚构**其他成员的分工、产物或贡献比例；若其他成员在仓库外确有兴趣/测试/设计贡献，应另附可核验的原件，不能用提交作者或问卷代填。
- 产品/需求、后端、前端、测试、文档与发布角色均由杜彬承担，AI 工具仅作执行辅助，不列为项目成员。

**周任务与验收**：

| 项 | 产物 | 验收结果 |
|---|---|---|
| P1/P2 UI 闭环 | `CompetencyAdminPanel.vue` 双评复核面板；`ReviewQueueView/InterviewView/TransferView` 会话自动带入匿名对照 | 管理端双评真实并列 2 位管理员记录、结论一致；P2 自动关联真实两段会话并成功导入回答；最新单 jar 上截图验收通过 |
| 真实模型容错 | `SessionService` 报告总分归一化（非数字时从已作答逐题分回算，标明来源） | `SessionServiceTest` 新增 `NaN` 场景通过；正常模型数值口径保持兼容 |
| 并发与检索难度证据 | `ConcurrencyFlowTest` 两线程真实 MySQL 并发；`KnowledgeRetrieverTest` 受控 6 查询同义基准 | 发现并修复首次报告并发生成时重复键异常后的快照读 NPE（改 `FOR UPDATE` 当前读 + 409 兜底）；并发用例连续 3 轮全过；受控基准 Recall@3 0/6→6/6、MRR 1.0 |
| 全量回归与证据归档 | `mvn test`、JUnit/JaCoCo/契约证据、真实运行证据 | **159/159 JUnit、71/71 接口、指令 84.24% / 行 86.66% / 方法 86.01%**；契约 71/71、API 123/123、页面 57/57、UI 5 步通过 |
| 单 jar 交付形态 | `node scripts/deploy.mjs` 重新构建并嵌入最新前端 | 单 jar 8081 上 `smoke-ui`、`smoke-pages`、`smoke-api`、`smoke-contract` 全通过；新页面在单 jar 上完成双评与自动带入截图 |
| 评分材料刷新 | 实用增量、同类对照、技术难点、数据库设计、提交材料索引、README、验证记录 | 全部增加 P1–P4 与实测数字；没有真实用户对照试验/其他成员产物等缺口如实标注，不编造 |

**关键修复记录**：`generateReport` 并发首次创建时，唯一键等待后原事务在 MySQL REPEATABLE READ 下普通 SELECT 可能仍看不到对方刚提交的报告行，导致 NPE；已改为 `SELECT ... FOR UPDATE` 当前读，并在仍不可见时返回明确的 409 `REPORT_GENERATING`。该问题由新增并发测试暴露，修复后连续复跑通过。

**本轮证据入口**：`docs/第九组后续改进验证记录.md`、`docs/evidence/group9/`、`docs/evidence/endpoint-coverage.md`、`docs/evidence/junit/`、`docs/evidence/jacoco/`。

## 复核路径

```bash
git log --date=short --format='%h %ad %s' --no-merges
node smoke/smoke-api.mjs            # 123 断言
node smoke/smoke-ui.mjs             # 5 步 UI（dev 5174）
node smoke/smoke-pages.mjs          # 57 断言页面布局巡检
UI_BASE=http://127.0.0.1:8081 node smoke/smoke-ui.mjs  # 5 步 UI（单 jar）
UI_BASE=http://127.0.0.1:8081 node smoke/smoke-pages.mjs  # 57 断言页面巡检（单 jar）
node smoke/consistency-check.mjs    # 23 断言，真实 DeepSeek 双样本
node smoke/tips-swipe.mjs           # 小贴士拖拽/点击/右滑
```

材料顺序与来源见 `docs/提交材料索引.md`；待办来源与优先级见 `docs/产品待办列表.md`。
