-- 错题复习队列（2026-12-23 第三条业务流程）
-- 从报告弱题入队，按轻量 SM-2 间隔复习：掌握拉长间隔、延后缩短 ease；到期一键转专项加练。
CREATE TABLE review_queue (
  id                BIGINT       NOT NULL AUTO_INCREMENT,
  user_id           BIGINT       NOT NULL,
  question_id       BIGINT       NOT NULL COMMENT '来源题目（question.id，用于同题去重）',
  position_id       BIGINT       NOT NULL,
  category          VARCHAR(16)  NOT NULL COMMENT 'TECH/PROJECT/SCENARIO/BEHAVIOR',
  stem_snapshot     VARCHAR(1000) NOT NULL COMMENT '入队时题干快照',
  source_session_id BIGINT       NULL COMMENT '首次入队的来源会话',
  last_score        DECIMAL(3,1) NULL COMMENT '最近一次得分（≤2 为弱题）',
  due_at            DATETIME     NOT NULL COMMENT '下次复习到期时间',
  interval_days     INT          NOT NULL DEFAULT 1,
  ease_factor       DECIMAL(3,2) NOT NULL DEFAULT 2.50,
  review_count      INT          NOT NULL DEFAULT 0,
  status            VARCHAR(12)  NOT NULL DEFAULT 'DUE' COMMENT 'DUE/MASTERED',
  created_at        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_review_user_question (user_id, question_id),
  KEY idx_review_user_due (user_id, status, due_at)
) ENGINE=InnoDB COMMENT='错题复习队列：轻量间隔复习，到期一键转专项加练';
