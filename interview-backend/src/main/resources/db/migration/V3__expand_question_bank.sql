-- =============================================================================
-- V3 题库扩容：Java/前端各 +10 题（抽题区分度），Python 岗补齐启用，知识库配齐 RAG 语料；
-- 顺带清理冒烟测试残留（SMOKE 题/岗位）。
-- 规则遵守：不改已应用的 V1/V2；管理端软删机制（deleted=自身id）不在此使用——SMOKE 数据
-- 不在任何迁移基线里，属于本地残留，直接物理清理（新库上这些 DELETE 均为无行命中，幂等安全）。
-- =============================================================================

-- ---------- 0. 清理冒烟残留（新库无这些数据，DELETE 全部空命中） ----------
DELETE FROM qa_round WHERE question_item_id IN (
    SELECT id FROM question_item WHERE question_id IN (
        SELECT id FROM question WHERE stem LIKE 'SMOKE%'));
DELETE FROM question_item WHERE question_id IN (
    SELECT id FROM question WHERE stem LIKE 'SMOKE%');
DELETE FROM question WHERE stem LIKE 'SMOKE%';
DELETE FROM knowledge_item WHERE position_id IN (SELECT id FROM position WHERE name LIKE 'SMOKE%');
-- 冒烟脚本通过 API 创建的知识条目（KB-011~KB-018，含一条真实主题的 GIL 条目）也属残留：
-- V2 基线最大编号为 KB-010，大于它的全部物理清理（新库空命中，幂等安全）
DELETE FROM knowledge_item WHERE kb_code > 'KB-010';
DELETE FROM position WHERE name LIKE 'SMOKE%';

-- ---------- 1. Python 算法工程师（岗位 3）补齐题库并启用 ----------
UPDATE position SET enabled = 1 WHERE id = 3;

INSERT INTO question (position_id, category, difficulty, stem, follow_up_hints) VALUES
 (3, 'TECH',     'MEDIUM', 'Python 的 GIL（全局解释器锁）是什么？它对多线程程序的实际影响是什么？', '["CPU密集与IO密集差异","multiprocessing绕过方式","PyPy与去GIL尝试"]'),
 (3, 'TECH',     'MEDIUM', '讲讲 Python 装饰器的原理，写一个带参数的装饰器需要注意什么？', '["闭包与funcuetools.wraps","装饰器执行时机","类装饰器"]'),
 (3, 'TECH',     'HARD',   'Python 的垃圾回收机制：引用计数为主，标记清除和分代回收分别解决什么问题？', '["循环引用问题","分代阈值","gc模块手动介入"]'),
 (3, 'TECH',     'MEDIUM', 'list 和 tuple 的区别？什么场景该用哪个？可变对象作函数默认参数有什么坑？', '["默认参数陷阱","不可变性与哈希","内存布局差异"]'),
 (3, 'SCENARIO', 'MEDIUM', '一个 Python 脚本处理 10GB 的日志文件导致内存爆掉，你会怎么改造？', '["生成器流式处理","分块与mmap","多进程并行切分"]'),
 (3, 'SCENARIO', 'HARD',   '一个 Flask 接口在并发下偶发数据库连接超时，你会怎么排查和修复？', '["连接池配置","线程安全","慢SQL与超时参数"]'),
 (3, 'PROJECT',  'MEDIUM', '介绍一个你用 Python 解决过的实际问题：数据规模、方案选型、遇到的效果瓶颈。', '["数据规模量化","库选型理由","性能对比数据"]'),
 (3, 'BEHAVIOR', 'EASY',   '你如何学习一门新的语言或框架？以最近一次学习经历为例。', '["学习路径","实践项目","输出与复盘"]'),
 (3, 'BEHAVIOR', 'MEDIUM', '算法题卡住很久做不出来时，你会怎么办？说说一次真实经历。', '["求助时机","拆解问题的方法","事后补课"]');

-- ---------- 2. Java 后端（岗位 1）+10 题 ----------
INSERT INTO question (position_id, category, difficulty, stem, follow_up_hints) VALUES
 (1, 'TECH',     'MEDIUM', 'MySQL 的可重复读隔离级别下，间隙锁（Gap Lock）解决什么问题？什么场景下会出现幻读？', '["间隙锁与临键锁范围","当前读与快照读","幻读的实际案例"]'),
 (1, 'TECH',     'MEDIUM', 'Spring 的 @Transactional 什么情况下会失效？至少说出三种场景和原因。', '["自调用与代理机制","异常被捕获吞掉","非public方法与final"]'),
 (1, 'TECH',     'HARD',   'JVM 的分代垃圾回收：对象什么时候进老年代？CMS 和 G1 的取舍是什么？', '["晋升年龄阈值与大对象","停顿时间与吞吐量取舍","G1的Region设计"]'),
 (1, 'TECH',     'MEDIUM', '接口幂等性有哪些常见设计方案？各自的适用场景和代价是什么？', '["唯一索引与去重表","token机制","分布式锁与状态机"]'),
 (1, 'TECH',     'HARD',   '消息队列如何保证消息不丢？生产端、Broker、消费端分别要做什么？', '["confirm机制与持久化","手动ack与幂等消费","顺序消息"]'),
 (1, 'SCENARIO', 'HARD',   '线上服务突然频繁 Full GC，你会怎么定位原因？给出排查步骤。', '["jstat与GC日志","堆dump分析大对象","内存泄漏常见来源"]'),
 (1, 'SCENARIO', 'MEDIUM', '设计一个优惠券发放接口：防超发、防重复领取、高并发下怎么保证正确性？', '["库存扣减方案","用户维度唯一约束","热点账户与异步化"]'),
 (1, 'PROJECT',  'HARD',   '你的项目里有没有做过数据库或缓存的读写分离/分库分表？讲讲方案和遇到的问题。', '["数据量与切分键选择","跨分片查询问题","扩容迁移方案"]'),
 (1, 'BEHAVIOR', 'MEDIUM', '如果你负责的模块出了线上事故，你会怎么复盘？说说一次真实经历。', '["时间线还原","根因与责任边界","改进措施落地"]'),
 (1, 'BEHAVIOR', 'EASY',   '接下来一到三年，你的技术成长计划是什么？为什么选这个方向？', '["方向与岗位匹配","具体学习路径","阶段性目标"]');

-- ---------- 3. Web 前端（岗位 2）+10 题 ----------
INSERT INTO question (position_id, category, difficulty, stem, follow_up_hints) VALUES
 (2, 'TECH',     'MEDIUM', '浏览器 HTTP 缓存：强缓存和协商缓存分别怎么工作？实际项目里怎么组合使用？', '["Cache-Control优先级","ETag与Last-Modified","HTML不走强缓存的原因"]'),
 (2, 'TECH',     'MEDIUM', '前端跨域是什么？CORS 的简单请求和预检请求有什么区别？', '["预检触发条件","带cookie的凭证请求","与代理方案的取舍"]'),
 (2, 'TECH',     'HARD',   '讲讲 HTTPS 的握手过程，对称加密和非对称加密各自用在哪里？', '["证书链与信任来源","TLS1.3的变化","中间人攻击防御"]'),
 (2, 'TECH',     'MEDIUM', 'XSS 和 CSRF 的攻击原理是什么？前端分别怎么防御？', '["存储型与反射型XSS","CSRF Token与SameSite","CSP的作用"]'),
 (2, 'TECH',     'HARD',   'TypeScript 相比 JavaScript 在工程上的价值是什么？any 和 unknown 的区别？', '["类型收窄与类型守卫","泛型的实际收益","渐进式迁移策略"]'),
 (2, 'SCENARIO', 'HARD',   '首屏加载要 8 秒，你会怎么把 LCP 优化到 2.5 秒以内？给出完整方案。', '["资源体积分析与拆包","SSR或预渲染取舍","关键路径与预加载"]'),
 (2, 'SCENARIO', 'MEDIUM', '两个团队并行开发同一个前端项目，公共组件经常互相改坏，你会怎么治理？', '["组件库与版本管理","约定式提交与CR","单测与变更日志"]'),
 (2, 'PROJECT',  'MEDIUM', '介绍一个你做过的前端工程化改进：脚手架、构建优化或组件库建设，讲讲收益数据。', '["改进前后的量化对比","推行阻力与解决","维护成本考量"]'),
 (2, 'BEHAVIOR', 'MEDIUM', '产品经理提的需求你觉得技术实现不合理，你会怎么沟通？举个实际例子。', '["理解真实诉求","替代方案论证","向上同步时机"]'),
 (2, 'BEHAVIOR', 'EASY',   '你怎么保证自己写的代码质量？说说你现在的自测习惯。', '["自测清单","单元测试覆盖","代码评审心态"]');

-- ---------- 4. 知识库扩容（RAG 语料；kb_code 延续 V2 序号） ----------
INSERT INTO knowledge_item (kb_code, position_id, topic, content) VALUES
 ('KB-011', 1, 'MySQL 事务与锁', '可重复读通过 MVCC 快照读避免大部分幻读，但当前读（select for update）靠临键锁（记录锁+间隙锁）阻止插入。间隙锁在等值查询命中记录时退化为记录锁。死锁排查 show engine innodb status。'),
 ('KB-012', 1, 'Spring 事务失效场景', '同类自调用（绕过代理）、方法非 public、异常被 catch 吞掉、默认只回滚 RuntimeException 与 Error、多线程调用、传播行为误用。解法：注入自身代理或拆类，rollbackFor 指定受检异常。'),
 ('KB-013', 1, 'JVM 垃圾回收', '对象优先在 Eden 分配，Survivor 晋升年龄默认 15，大对象直接进老年代。CMS 关注最短停顿但有碎片，G1 按 Region 分块可预测停顿，适合大堆。排查：jstat -gcutil 看各代占比，jmap dump 后用 MAT 找大对象与泄漏。'),
 ('KB-014', 1, '接口幂等设计', '方案谱系：数据库唯一索引（最强）、去重表、前端 token + Redis 校验、状态机约束（只允许合法迁移）、乐观锁版本号。选择依据：并发强度、是否跨服务、能否接受失败重试。防重与防超发常组合使用。'),
 ('KB-015', 1, '消息可靠性', '生产端：发送确认（confirm/事务）+ 本地消息表重试。Broker：持久化 + 集群副本。消费端：手动 ack + 幂等消费（唯一键或去重表）+ 死信队列兜底。顺序性：分区路由 + 单线程消费。'),
 ('KB-016', 1, '线上事故复盘', '复盘结构：时间线（发现-定位-恢复各耗时）→ 直接原因与根因（5 Whys）→ 影响面量化 → 短期修复与长期改进（监控补点、预案演练）→ 责任边界（对事不对人）。改进项要有 owner 与截止时间。'),
 ('KB-017', 2, 'HTTP 缓存与跨域', '强缓存 Cache-Control: max-age 优先于 Expires；协商缓存 ETag/If-None-Match 优先于 Last-Modified。HTML 用 no-cache，带 hash 的静态资源可 immutable。CORS：非简单请求先发 OPTIONS 预检；带 cookie 需 credentials 且 origin 不能为 *。'),
 ('KB-018', 2, 'HTTPS 与 Web 安全', 'TLS 握手用非对称交换密钥（ECDHE），之后对称加密通信；证书链校验防中间人。XSS 防御：输出转义 + CSP + HttpOnly cookie。CSRF 防御：CSRF Token + SameSite=Lax/Strict。不要把敏感逻辑放前端。'),
 ('KB-019', 2, '首屏性能指标', '核心指标 LCP（≤2.5s）、FID/INP、CLS。优化路径：分析打包体积（bundle analyzer）→ 路由懒加载与代码分割 → 关键资源 preload、非关键 defer → 图片 WebP/懒加载 → 弱网场景 SSR/预渲染 → 用 Lighthouse 与真实用户数据（RUM）闭环。'),
 ('KB-020', 2, '前端工程化治理', '公共组件治理：组件库独立版本化（semver）+ 变更日志 + 破坏性变更走大版本；CR 重点看 API 设计与向后兼容；Storybook 做视觉回归。改进收益要量化：构建时长、包体积、重复代码率。'),
 ('KB-021', 3, 'Python GIL 与并发', 'GIL 保证同一时刻仅一个线程执行字节码：CPU 密集多线程无收益甚至更慢，IO 密集（网络/文件）多线程有效。CPU 密集用 multiprocessing 或 C 扩展。3.12 后仍有 GIL，no-GIL 尝试在 3.13 实验分支。'),
 ('KB-022', 3, 'Python 内存与垃圾回收', '引用计数为主（计数归零立即回收），标记清除解决循环引用，分代回收（0/1/2 代）降低扫描频率。默认参数用可变对象会跨调用共享。大文件处理：生成器逐行、分块读、mmap。'),
 ('KB-023', 3, 'Python 工程化', '依赖管理 venv/pip-tools 或 uv；代码规范 black + ruff；类型标注 mypy 渐进启用；Flask/SQLAlchemy 生产要点：gunicorn 多 worker、连接池 pool_size 与超时、慢 SQL 日志。');
