-- =============================================================================
-- AI 模拟面试与能力提升平台 — 建表脚本（基线版）
-- MySQL 8.0+ / InnoDB / utf8mb4 / 库 interview_system
-- 依据：docs/数据库设计.md v1（两者必须同步修改）
-- 后端接入 Flyway 时本文件作为 V1__baseline.sql 的母本
-- =============================================================================

CREATE DATABASE IF NOT EXISTS interview_system
  DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE interview_system;

-- 1. 统一账号表 ---------------------------------------------------------------
CREATE TABLE sys_user (
  id            BIGINT       NOT NULL AUTO_INCREMENT,
  email         VARCHAR(64)  NOT NULL COMMENT '登录凭据',
  password_hash VARCHAR(100) NOT NULL COMMENT 'BCrypt',
  display_name  VARCHAR(20)  NOT NULL,
  role          VARCHAR(10)  NOT NULL DEFAULT 'USER' COMMENT 'USER/ADMIN，注册接口固定写 USER',
  created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  last_login_at DATETIME     NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_user_email (email)
) ENGINE=InnoDB COMMENT='统一账号（练习者/管理员）';

-- 2. 岗位（不删除只停用） ------------------------------------------------------
CREATE TABLE position (
  id          BIGINT       NOT NULL AUTO_INCREMENT,
  name        VARCHAR(50)  NOT NULL,
  description VARCHAR(500) NOT NULL COMMENT '技术栈与面试侧重点',
  enabled     TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '0=停用：进行中会话可完成，不可新发起',
  created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_position_name (name)
) ENGINE=InnoDB COMMENT='岗位：题库/知识库/评分侧重总开关（BR1）';

-- 3. 题库（软删除 deleted=0/id） ----------------------------------------------
CREATE TABLE question (
  id              BIGINT       NOT NULL AUTO_INCREMENT,
  position_id     BIGINT       NOT NULL,
  category        VARCHAR(10)  NOT NULL COMMENT 'TECH/PROJECT/SCENARIO/BEHAVIOR',
  difficulty      VARCHAR(6)   NOT NULL COMMENT 'EASY/MEDIUM/HARD',
  stem            VARCHAR(500) NOT NULL COMMENT '题干',
  follow_up_hints JSON         NULL COMMENT '追问考点提示数组（LLM 追问锚点）',
  deleted         BIGINT       NOT NULL DEFAULT 0 COMMENT '0=有效；已删=自身id（释放唯一键）',
  created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_question_pick (position_id, category, difficulty, deleted)
) ENGINE=InnoDB COMMENT='题库（管理端维护；会话使用题目快照，1.2）';

-- 4. 知识库条目（软删除） ------------------------------------------------------
CREATE TABLE knowledge_item (
  id          BIGINT        NOT NULL AUTO_INCREMENT,
  kb_code     VARCHAR(16)   NOT NULL COMMENT '对外引用编号 KB-001…（报告证据）',
  position_id BIGINT        NOT NULL,
  topic       VARCHAR(100)  NOT NULL,
  content     VARCHAR(5000) NOT NULL COMMENT 'RAG 检索语料',
  deleted     BIGINT        NOT NULL DEFAULT 0,
  created_at  DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at  DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_kb_code (kb_code),
  KEY idx_kb_position (position_id, deleted),
  FULLTEXT KEY ft_kb_content (topic, content) WITH PARSER ngram COMMENT 'A4 关键词检索起步版'
) ENGINE=InnoDB COMMENT='知识库条目（RAG 语料；历史报告引用快照不受编辑影响，1.7）';

-- 5. 面试会话（状态机载体） ----------------------------------------------------
CREATE TABLE interview_session (
  id             BIGINT       NOT NULL AUTO_INCREMENT,
  user_id        BIGINT       NOT NULL,
  position_id    BIGINT       NOT NULL,
  position_name  VARCHAR(50)  NOT NULL COMMENT '快照',
  status         VARCHAR(14)  NOT NULL DEFAULT 'IN_PROGRESS'
                 COMMENT 'IN_PROGRESS/PENDING_REPORT/COMPLETED/ABANDONED',
  version        INT          NOT NULL DEFAULT 1 COMMENT '乐观锁（D5）',
  started_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '每日限额统计基准（A5）',
  last_active_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '懒判定24h窗口基准（B1）',
  finished_at    DATETIME     NULL COMMENT '进入 PENDING_REPORT 时刻',
  created_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_session_user_status (user_id, status),
  KEY idx_session_user_start (user_id, started_at) COMMENT '每日限额 COUNT',
  KEY idx_session_lazy (status, last_active_at) COMMENT '懒判定扫描'
) ENGINE=InnoDB COMMENT='面试会话：IN_PROGRESS→PENDING_REPORT→COMPLETED；IN_PROGRESS 超24h 懒判定→ABANDONED';

-- 6. 会话题单行（题目快照） ----------------------------------------------------
CREATE TABLE question_item (
  id              BIGINT      NOT NULL AUTO_INCREMENT,
  session_id      BIGINT      NOT NULL,
  question_id     BIGINT      NULL COMMENT '追溯用；快照后题目可被删',
  question_index  INT         NOT NULL COMMENT '1–5',
  stem            VARCHAR(500) NOT NULL COMMENT '创建会话时快照',
  category        VARCHAR(10) NOT NULL COMMENT '快照',
  difficulty      VARCHAR(6)  NOT NULL COMMENT '快照',
  status          VARCHAR(10) NOT NULL DEFAULT 'UNANSWERED' COMMENT 'UNANSWERED/ANSWERED，只进不退（BR4）',
  follow_up_count INT         NOT NULL DEFAULT 0 COMMENT '0–2（B4）',
  version         INT         NOT NULL DEFAULT 1 COMMENT '题目行乐观锁（D5）',
  created_at      DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at      DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_item_session_index (session_id, question_index)
) ENGINE=InnoDB COMMENT='会话题单：UNANSWERED=未作答（不计分不记0，BR3）';

-- 7. 问答链逐轮记录（幂等键落库） ----------------------------------------------
CREATE TABLE qa_round (
  id               BIGINT      NOT NULL AUTO_INCREMENT,
  question_item_id BIGINT      NOT NULL,
  seq              INT         NOT NULL COMMENT '题内序号：0=主问,1=答,2=追问…',
  role             VARCHAR(12) NOT NULL COMMENT 'INTERVIEWER/USER',
  content          TEXT        NULL COMMENT 'USER 轮 ≤2000 服务端校验',
  follow_up_state  VARCHAR(8)  NULL COMMENT '仅 INTERVIEWER 追问轮：PENDING/READY/FAILED（C1/C2）',
  answer_token     VARCHAR(36) NULL COMMENT 'UNIQUE；仅 USER 轮，幂等键落库（D1）',
  finalized_at     DATETIME    NULL COMMENT 'USER 轮定稿时间戳',
  created_at       DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_round_token (answer_token) COMMENT 'MySQL 允许多行 NULL，INTERVIEWER 轮不受影响',
  KEY idx_round_item (question_item_id, seq)
) ENGINE=InnoDB COMMENT='问答链：首次提交答案=同事务写 USER 轮+PENDING 追问轮+更新题目/会话';

-- 8. 评估报告（JSON 快照，每会话一份） ------------------------------------------
CREATE TABLE report (
  id              BIGINT       NOT NULL AUTO_INCREMENT,
  session_id      BIGINT       NOT NULL COMMENT 'UNIQUE=生成互斥的数据层守门（D3）',
  status          VARCHAR(10)  NOT NULL DEFAULT 'GENERATING' COMMENT 'GENERATING/COMPLETED/FAILED',
  total_score     DECIMAL(3,1) NULL COMMENT '仅 COMPLETED 回填',
  answered_count  INT          NULL COMMENT '计分分母，未作答不计入（BR3）',
  payload         JSON         NULL COMMENT '全量报告快照，含 kb 引用+引用当时正文摘要（1.7）',
  generated_at    DATETIME     NULL,
  created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_report_session (session_id)
) ENGINE=InnoDB COMMENT='报告生成后只读（BR5）；FAILED 重试 UPDATE 同一行，不产生第二份';
