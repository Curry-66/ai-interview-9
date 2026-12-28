-- 第九组后续改进 P1/P2/P3（2026-12-28）
-- P1 岗位能力标注与定制卷盲评、P2 同能力陌生变式题复答、P3 跨轮改口证据对应
-- 原则：V1–V12 不改动，仅新增表与增量列（Flyway 只增不改）

CREATE TABLE position_competency (
  id           BIGINT       NOT NULL AUTO_INCREMENT,
  position_id  BIGINT       NOT NULL,
  code         VARCHAR(40)  NOT NULL COMMENT '能力项编码，如 DB-INDEX',
  name         VARCHAR(80)  NOT NULL COMMENT '能力项中文名',
  description  VARCHAR(300) NULL COMMENT '用人方关注的能力描述',
  sort_order   INT          NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  UNIQUE KEY uk_comp_position_code (position_id, code),
  KEY idx_comp_position (position_id, sort_order)
) ENGINE=InnoDB COMMENT='岗位能力项：盲评任务清单与变式题分组基准';

ALTER TABLE question
  ADD COLUMN competency_code VARCHAR(40) NULL COMMENT '岗位能力项编码' AFTER category,
  ADD COLUMN variant_group   VARCHAR(40) NULL COMMENT '同能力变式组：同编码不同组互为陌生变式题' AFTER competency_code;

ALTER TABLE qa_round
  ADD COLUMN evidence_status VARCHAR(16) NOT NULL DEFAULT 'VALID' COMMENT 'VALID/SUPERSEDED：跨轮改口后旧说法作废' AFTER follow_up_state,
  ADD COLUMN revision_note   VARCHAR(200) NULL COMMENT '跨轮改口说明（保留修正溯源）' AFTER evidence_status;

CREATE TABLE blind_review_record (
  id               BIGINT NOT NULL AUTO_INCREMENT,
  position_id      BIGINT NOT NULL,
  reviewer_id      BIGINT NOT NULL,
  paper_a_source   VARCHAR(16) NOT NULL COMMENT '揭晓后写入 NORMAL/CUSTOM',
  paper_b_source   VARCHAR(16) NOT NULL,
  judgments_json   TEXT        NOT NULL COMMENT '逐题覆盖判断快照',
  summary_json     TEXT        NOT NULL COMMENT '覆盖/遗漏/重复统计快照',
  created_at       DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_blind_position_time (position_id, created_at)
) ENGINE=InnoDB COMMENT='定制卷盲评记录：匿名判断→揭晓来源→统计任务覆盖差异';

CREATE TABLE answer_comparison (
  id                  BIGINT NOT NULL AUTO_INCREMENT,
  user_id             BIGINT NOT NULL,
  position_id         BIGINT NOT NULL,
  competency_code     VARCHAR(40) NOT NULL,
  first_question_id   BIGINT NOT NULL,
  variant_question_id BIGINT NOT NULL,
  first_answer        TEXT        NULL,
  variant_answer      TEXT        NULL,
  kept_points_json    TEXT        NULL COMMENT '盲评应保持不变的得分要点',
  verdict             VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/TRANSFER/MEMORIZED',
  created_at          DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at          DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_cmp_user_comp (user_id, competency_code, created_at)
) ENGINE=InnoDB COMMENT='首答与同能力陌生变式题复答对照：区分复述与迁移';

-- 岗位 1（Java 后端开发工程师）能力项种子：四条能力对应三个研讨验证点
INSERT INTO position_competency (position_id, code, name, description, sort_order) VALUES
  (1, 'DB-INDEX',    '数据库与索引设计', '索引结构、事务隔离、锁与分库分表设计', 1),
  (1, 'SPRING-JVM',  'Spring 与 JVM 工程实践', '事务生效边界、JVM 调优、接口幂等设计', 2),
  (1, 'TROUBLESHOOT','线上排查与高并发', '响应变慢、GC 抖动、消息可靠性与限流防超发', 3),
  (1, 'TEAM-DELIVERY','项目协作与复盘', '项目表达、方案分歧、事故复盘与成长规划', 4);

-- 岗位 1 题库能力标注与变式组（同能力项下不同 variant_group 互为陌生变式题）
UPDATE question SET competency_code='DB-INDEX',     variant_group='BPLUS-TREE'   WHERE id=1;
UPDATE question SET competency_code='TEAM-DELIVERY',variant_group='PROJECT-INTRO' WHERE id=2;
UPDATE question SET competency_code='TROUBLESHOOT', variant_group='LATENCY'      WHERE id=3;
UPDATE question SET competency_code='TEAM-DELIVERY',variant_group='DISAGREEMENT' WHERE id=4;
UPDATE question SET competency_code='DB-INDEX',     variant_group='TXN-ISOLATION'WHERE id=12;
UPDATE question SET competency_code='DB-INDEX',     variant_group='GAP-LOCK'     WHERE id=64;
UPDATE question SET competency_code='SPRING-JVM',   variant_group='TXN-FALLBACK' WHERE id=65;
UPDATE question SET competency_code='SPRING-JVM',   variant_group='JVM-GC'       WHERE id=66;
UPDATE question SET competency_code='SPRING-JVM',   variant_group='IDEMPOTENCY'  WHERE id=67;
UPDATE question SET competency_code='TROUBLESHOOT', variant_group='MQ-LOSSLESS'  WHERE id=68;
UPDATE question SET competency_code='TROUBLESHOOT', variant_group='FULL-GC'      WHERE id=69;
UPDATE question SET competency_code='TROUBLESHOOT', variant_group='COUPON-FLOOD' WHERE id=70;
UPDATE question SET competency_code='DB-INDEX',     variant_group='SHARDING'     WHERE id=71;
UPDATE question SET competency_code='TEAM-DELIVERY',variant_group='INCIDENT'     WHERE id=72;
UPDATE question SET competency_code='TEAM-DELIVERY',variant_group='GROWTH'       WHERE id=73;
