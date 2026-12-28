-- 第九组后续改进 P1–P4 收口（2026-12-28）
-- 只增不改：V13/V14 已应用，本迁移补齐「盲评证据」「匿名迁移对照」「轮次改口/重试溯源」「知识分类与同义检索」。

-- ---------- P1：能力项评分要点 + 盲评记录状态与题目快照 ----------
ALTER TABLE position_competency
  ADD COLUMN rubric_json TEXT NULL COMMENT '同一能力项在首答/变式复答间保持一致的评分要点 JSON' AFTER description;

ALTER TABLE blind_review_record
  ADD COLUMN paper_a_ids_json TEXT NULL COMMENT '匿名卷 A 题目 ID 顺序快照（服务端持有）' AFTER paper_b_source,
  ADD COLUMN paper_b_ids_json TEXT NULL COMMENT '匿名卷 B 题目 ID 顺序快照（服务端持有）' AFTER paper_a_ids_json,
  ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING（未揭晓）/REVEALED' AFTER reviewer_id,
  ADD COLUMN submitted_at DATETIME NULL COMMENT '提交逐题覆盖判断的时间' AFTER summary_json;

UPDATE blind_review_record
SET status = 'REVEALED'
WHERE summary_json LIKE '%"revealed":true%';

-- ---------- P2：匿名首答/变式答对照 ----------
ALTER TABLE answer_comparison
  ADD COLUMN rubric_json TEXT NULL COMMENT '创建时固化的能力要点清单（两种业务背景共用）' AFTER variant_answer,
  ADD COLUMN answer_a_source VARCHAR(16) NULL COMMENT 'ORIGINAL/VARIANT：A 槽来源（揭晓前仅服务端持有）' AFTER rubric_json,
  ADD COLUMN answer_b_source VARCHAR(16) NULL COMMENT 'ORIGINAL/VARIANT：B 槽来源' AFTER answer_a_source,
  ADD COLUMN judgments_json TEXT NULL COMMENT '逐要点盲评命中快照' AFTER answer_b_source,
  ADD COLUMN missing_points_json TEXT NULL COMMENT '首答缺失要点（揭晓后按来源回填）' AFTER kept_points_json,
  ADD COLUMN explanation VARCHAR(1000) NULL COMMENT '复答解题思路与迁移判定说明' AFTER verdict,
  ADD COLUMN reviewer_id BIGINT NULL COMMENT '提交盲评的评审人' AFTER explanation,
  ADD COLUMN reviewed_at DATETIME NULL COMMENT '盲评揭晓时间' AFTER reviewer_id,
  ADD COLUMN first_session_id BIGINT NULL COMMENT '首答来源会话（可选）' AFTER reviewed_at,
  ADD COLUMN variant_session_id BIGINT NULL COMMENT '变式复答来源会话（可选）' AFTER first_session_id;

-- ---------- P3：轮次溯源（改口指向 + 重试次数/最后错误） ----------
ALTER TABLE qa_round
  ADD COLUMN supersedes_seq INT NULL COMMENT '本轮为更正轮时，指向被更正的旧 USER 轮 seq' AFTER revision_note,
  ADD COLUMN superseded_by_seq INT NULL COMMENT '旧轮作废时，指向发起更正的 USER 轮 seq' AFTER supersedes_seq,
  ADD COLUMN retry_count INT NOT NULL DEFAULT 0 COMMENT '追问同轮重试次数（超时/失败后不新增轮次）' AFTER superseded_by_seq,
  ADD COLUMN last_error VARCHAR(240) NULL COMMENT '追问最后失败原因（重试成功后清空）' AFTER retry_count;

-- ---------- P4：知识条目岗位内分类 + 同义表达别名 ----------
ALTER TABLE knowledge_item
  ADD COLUMN category VARCHAR(16) NULL COMMENT 'TECH/PROJECT/SCENARIO/BEHAVIOR：检索硬过滤分类' AFTER position_id,
  ADD COLUMN aliases VARCHAR(500) NULL COMMENT '同义表达/别名，参与召回但不进入报告正文' AFTER content;

UPDATE knowledge_item SET category = CASE
  WHEN topic LIKE '%分歧%' OR topic LIKE '%事故%' OR topic LIKE '%表达%' OR topic LIKE '%协作%'
       OR topic LIKE '%沟通%' OR topic LIKE '%非技术%' OR topic LIKE '%职业%' THEN 'BEHAVIOR'
  WHEN topic LIKE '%慢查询%' OR topic LIKE '%排查%' OR topic LIKE '%漏测%' OR topic LIKE '%压缩%'
       OR topic LIKE '%归因%' OR topic LIKE '%走查%' OR topic LIKE '%定位%' THEN 'SCENARIO'
  WHEN topic LIKE '%项目%' OR topic LIKE '%工程化%' OR topic LIKE '%上线%' THEN 'PROJECT'
  ELSE 'TECH' END
WHERE category IS NULL;

UPDATE knowledge_item SET aliases = CASE kb_code
  WHEN 'KB-001' THEN 'B+树,哈希索引,联合索引,最左前缀,索引结构,MySQL索引'
  WHEN 'KB-002' THEN '慢SQL,慢查询,执行计划,EXPLAIN,索引失效,接口变慢,数据库卡顿'
  WHEN 'KB-003' THEN 'Redis,RDB,AOF,持久化,快照'
  WHEN 'KB-004' THEN '缓存穿透,缓存击穿,缓存雪崩,空值缓存,热点key'
  WHEN 'KB-005' THEN '技术分歧,方案分歧,意见不一致,协作冲突'
  WHEN 'KB-011' THEN '幻读,不可重复读,间隙锁,临键锁,MVCC,事务隔离,多版本并发控制'
  WHEN 'KB-012' THEN '事务失效,事务不生效,Transactional,自调用,代理失效'
  WHEN 'KB-013' THEN 'GC,垃圾回收,Full GC,老年代,内存泄漏,分代回收'
  WHEN 'KB-014' THEN '幂等,重复提交,防重,唯一索引,去重表,乐观锁'
  WHEN 'KB-015' THEN '消息丢失,消息不丢,可靠投递,死信队列,重复消费,confirm'
  WHEN 'KB-016' THEN '事故复盘,故障复盘,根因分析,postmortem'
  ELSE NULL END
WHERE aliases IS NULL;

UPDATE position_competency SET rubric_json = CASE code
  WHEN 'DB-INDEX' THEN '["索引结构与适用场景（B+树/哈希/联合索引）","事务隔离级别与并发异常","锁范围与幻读治理（间隙锁/临键锁）","执行计划与索引失效排查"]'
  WHEN 'SPRING-JVM' THEN '["Spring 代理机制与事务失效边界","JVM 内存分区与对象晋升","垃圾回收器取舍与停顿目标","幂等/防重方案与代价"]'
  WHEN 'TROUBLESHOOT' THEN '["先定影响面与观测指标","沿链路分层定位（DB/CPU/GC/网络）","给出短期止损与长期修复","验证恢复并防复发"]'
  WHEN 'TEAM-DELIVERY' THEN '["说清业务背景与个人职责边界","冲突中基于数据或实验沟通","事故复盘对事不对人","成长目标可衡量且有行动"]'
  ELSE NULL END
WHERE position_id = 1 AND rubric_json IS NULL;
