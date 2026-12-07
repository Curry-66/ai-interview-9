# 四个问题的修复记录（2026-12-02）

## 一、问题 1：登录后整页发灰、侧栏没导航，刷新才正常

**根因**：`api/session.js` 的 `getUser()` 读 `sessionStorage`，它不是 Vue 的响应式源。`App.vue` 里
`const user = computed(() => getUser())` 在登录页挂载时求值成 `null`，computed 把结果永久缓存，登录跳转后不会重算
→ `navItems` 恒为 `[]`，侧栏 NAV 整片消失；`avatarChar` 退化成 `?`。刷新等于重新挂载，所以"刷新就好了"。

**修法**（`src/api/session.js`、`src/App.vue`）
- 新增 `export const currentUser = ref(getUser())` 作为响应式唯一真相源
- `setUser` / 新增的 `patchUser` / `clearSession` 全部同步该 ref
- `App.vue` 改为 `const user = currentUser`（直接引用，不再 computed 包一层）
- `getUser()` 保留，仅给路由守卫做一次性读取

**验收**：注册即登录跳转 `/positions`，不做任何刷新，侧栏 3 个导航项立刻在位、用户名 `杜彬`、标题颜色 `rgb(28,28,27)`。

## 二、问题 2：小贴士只能点不能滑

**根因**：只绑了 `@touchstart/@touchend`，且读 `e.changedTouches[0].clientX` —— 桌面鼠标根本没有 `changedTouches`，功能等于不存在。

**修法**（`src/App.vue`）
- 换 `pointerdown / pointermove / pointerup / pointercancel`，一套事件同时覆盖鼠标与触摸
- `setPointerCapture` 保证指针移出卡片后仍跟手；阻尼位移上限 76px；超过 52px 才翻页
- `touch-action: pan-y`（纵向照常滚动）、`user-select: none`、`cursor: grab/grabbing`
- 拖拽后的首个 `click` 用 `justDragged` 标记吞掉，避免"拖完又跳一条"；纯点击仍可切下一条

**验收**：拖 -84px 时 `transform = matrix(1,0,0,1,-72.6,0)`，翻到下一条且圆点索引变 1；右拖正确回退。

## 三、问题 3：希望能进个人资料

**后端**（`AuthController` / `AuthService` / `AuthDto` / `TokenStore` / `BizException`）
- `PUT /api/v1/auth/me`：改显示名（≤20 字）。改名后 `TokenStore.refreshDisplayName` 同步活跃 token 内的 `LoginUser` 快照
- `PUT /api/v1/auth/me/password`：校验当前密码、拒绝新旧相同，成功后**撤销该用户全部 token**（凭据轮换）
- `GET /auth/me` 新增 `createdAt` / `lastLoginAt`
- `BizException` 补 `badRequest(code, msg)` 重载
- `docs/openapi.yaml` 补两个 PUT 接口 + `MeResp` schema（YAML 已校验，paths=21）

**前端**
- 新增 `/profile` 路由（`roles: ['USER','ADMIN']`）与 `ProfileView.vue`
- 视觉：左侧黑底身份卡（68px 黄方块首字母 + 加入时间 / 上次登录 / 角色 chip）为全页唯一重音，右侧两张安静白卡分别管显示名与密码
- 侧栏左下「头像 + 姓名」整块可点进资料页（hover 浮出箭头），账号菜单也加了「个人资料」
- 空态文案：`文字作答测不出语音指标` 一类的说明代替裸「—」

**接口实测**：改名 200 / 空名 400 / 密码错 400 `PASSWORD_MISMATCH` / 新旧相同 400 `PASSWORD_UNCHANGED` / 未登录 401；
改密码后旧 token 401、旧密码登录 401、新密码登录 200。测试账号已注销清理。

## 四、问题 4：AI 服务不可用

**不是代码问题**。`application.yml` 里 `api-key: ${DEEPSEEK_API_KEY:}` 默认空，而后端是裸 `java -jar` 启动、没注入该变量，
`LlmProperties.isAvailable()` 返回 false，C4 健康检查把三个岗位全部标成 `aiAvailable: false`，于是"发起面试"被拦。

**已恢复**：带 key 重启后三岗位 `aiAvailable=true`。今后启动必须：
`DEEPSEEK_API_KEY=sk-xxx java -jar interview-backend/target/interview-backend-0.1.0.jar`

### 真实 DeepSeek 端到端实测
| 环节 | 结果 |
| --- | --- |
| 出题 | 201，5 题，0.1s |
| 追问 | 每题自动 2 轮（正好 B4 上限），共 10 次，每次约 1.0–1.8s |
| 报告 | COMPLETED，8.2s，5 条逐题点评 + 亮点/不足/练习计划 |
| 成长曲线 | 按岗位分线，1 个点 |

我还故意投喂了错位答案：模型准确识别"五题首答全部偏题"，每维都给 1.0 分并逐条引用原话作为证据 —— BR6（评分必带评语）成立。

## 五、顺手修掉的坑

1. **追问提示词里 `positionName` 传了 `null`** → 渲染成「目标岗位：null」。改为从会话取岗位名，追问明显更贴题。
2. **岗位卡 `.off { opacity: .65 }`**：正文实际对比度掉到约 2.6:1，整页像"没渲染完"——这是"页面发灰"的另一半来源。改为不压暗、取消 hover 承诺、卡片内补一行「AI 服务暂停，暂时开不了新场次」。
3. **报告页表达指标三个「—」**像数据丢了 → 三项全空时换成一句说明为什么留空。
4. **`plan[].kbRef` 为空**时原本渲染「（无知识库引用）」挂在每条建议后 → 空则整段省略。
5. **窄屏外壳塌了**：侧栏锁 220px 把主区挤成一条，资料页黑卡变竖排。新增 860px 断点：shell 竖向、侧栏翻 sticky 横条、nav 横滚、贴士隐藏。420/768/1024/1280 四档均无横向溢出。

`docs/风格规范-Scoot.md` 新增第 7 节，把「不可用不许用 opacity」「空指标要给理由」「侧栏翻横条」「拖拽用 pointer 事件」四条固化成规范。

## 六、发现但未做的缺口（需要你拍板）

**RAG 知识库引用整条链没接上。** `generateFollowUp` / `evaluateAnswer` 传进去的是 `List.of()`，
`ReportRequest` 压根没有 `ragSnippets` 字段，但报告提示词却要求"kbRefs 只能引用用户消息中出现的知识库编号"
—— 用户消息里没有任何编号，模型只能返回 `[]` 才不违反"禁止编造"。所以「知识库引用」这个卖点实际从未生效。

要接上需三步：`ReportRequest` 加 KB 列表 → `SessionService.doGenerate` 查该岗位的 `knowledge_item` 传进去 →
提示词里列出 `KB-编号 + 标题`。这是独立一轮的活，牵涉 C2 证据校验，建议单独做。

**遗留测试账号**：`qa*/e2e*/fup*/real*/probe*@tmp.local`，密码统一 `test12345`（部分已软删）。

---

# 二轮追加（2026-12-02 晚）

## 七、RAG 知识库引用已接上 ✅

上面第六节的缺口已经落地。实测（会话 40，真实 DeepSeek）：四维共 9 个 kbRefs、4 条练习计划全带编号，且全部落在岗位 1 的引用池内（KB-002 / KB-004 / KB-005 / KB-014）。

**接法**（岗位知识库只有 3–11 条，全量注入即可；将来单岗位超过约 50 条再升级向量/BM25 检索）：

| 改动 | 文件 | 说明 |
| --- | --- | --- |
| 请求结构加引用池 | `llm/LlmClient.java` | `ReportRequest.knowledge = List<Kb(code, topic, content)>` |
| 查池 + 注入 | `session/SessionService.java` | `knowledgePool(positionId)` 查 `knowledge_item`（deleted=0）传给报告 |
| 追问检索 | 同上 | `retrieveKb` 按字符二元组重合度挑 top-2 语料，零分词器依赖 |
| 提示词改造 | `llm/DeepSeekLlmClient.java` | 池子渲染成「知识库清单（编号 \| 主题 \| 要点）」，要求只能从清单里选编号 |
| 硬校验 | `SessionService.sanitizeKbRefs` | 池外编号一律剔除（四维 kbRefs + plan.kbRef）——宁可没有引用，也不展示假编号 |

## 八、贴士关闭后用户区窜到导航下面（已修）

**根因**：`margin-top: auto` 这个「贴底弹簧」挂在贴士卡上，叉掉贴士弹簧就没了，`.sidebar-foot` 又是 `margin-top: 0`，于是紧贴导航。修法是把弹簧移给常驻的用户区——贴士显隐都不再影响布局。实测关闭前后用户区距底均为 20px。

**通用结论**：flex column 里「谁贴底」要由常驻元素自己持有 auto margin，不能让可选元素代持。

## 九、真实数据下暴露的三处 UI 瑕疵（已修）

1. **引用标签对比度**：`.dim-refs` 的 `#A69A00` 在 11px 下只有 2.9:1——此前 kbRefs 恒空所以从未渲染、从未暴露。改 `#5f5f59` + `#F4F3EE` 底 chip。
2. **亮点与不足串成一整段**：多条内容用空格拼接没法读，改成 ✅/⚠️ 前缀的逐条列表，空态各配一句指引。
3. **追问提示词里的 `null` 岗位名**：随 RAG 一起复验，追问已能贴合题目与岗位。

## 验证材料

- `output/2026-12-02-fix-verify/ui-13-tip-dismissed.png` — 贴士关闭后用户区仍贴底
- `output/2026-12-02-fix-verify/ui-14-report-kbrefs.png` — 报告带知识库引用
- `output/2026-12-02-fix-verify/ui-15-highlights-list.png` — 亮点/不足逐条列表
- `output/2026-12-02-fix-verify/rag-check.py` — RAG 引用校验脚本（合法池从 `/admin/knowledge-items` 查，不能硬编码）
