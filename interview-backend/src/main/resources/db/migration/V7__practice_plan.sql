-- 练习计划与打卡 + 审计日志（2026-12-21）
-- 计划由 COMPLETED 报告的最弱两个维度生成；任务每日可打卡一次，累计 3 次完成。
-- 审计日志记录登录/会话/报告/计划/管理端关键写操作，供 /me/audit-log 只读查询。

CREATE TABLE study_plan (
  id               BIGINT      NOT NULL AUTO_INCREMENT,
  user_id          BIGINT      NOT NULL,
  position_id      BIGINT      NOT NULL,
  position_name    VARCHAR(50) NOT NULL COMMENT '岗位快照',
  source_session_id BIGINT     NULL COMMENT '生成计划的来源报告会话',
  title            VARCHAR(80) NOT NULL,
  status           VARCHAR(12) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/COMPLETED/ARCHIVED',
  created_at       DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at       DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_plan_user_status (user_id, status)
) ENGINE=InnoDB COMMENT='练习计划：从报告弱项生成，状态 ACTIVE→COMPLETED/ARCHIVED';

CREATE TABLE plan_task (
  id            BIGINT       NOT NULL AUTO_INCREMENT,
  plan_id       BIGINT       NOT NULL,
  dim           VARCHAR(16)  NOT NULL COMMENT 'correctness/depth/logic/match',
  label         VARCHAR(20)  NOT NULL,
  current_score DECIMAL(3,1) NULL COMMENT '生成时的维度分',
  target_score  DECIMAL(3,1) NOT NULL COMMENT '目标分（不超过 5）',
  target_checkins INT        NOT NULL DEFAULT 3,
  checkin_count INT          NOT NULL DEFAULT 0,
  status        VARCHAR(10)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/DONE',
  due_date      DATE         NULL,
  sort_order    INT          NOT NULL DEFAULT 0,
  created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_plan_task_dim (plan_id, dim),
  KEY idx_task_plan_status (plan_id, status)
) ENGINE=InnoDB COMMENT='计划任务：一个弱项维度一条，累计打卡达目标后 DONE';

CREATE TABLE plan_checkin (
  id           BIGINT      NOT NULL AUTO_INCREMENT,
  task_id      BIGINT      NOT NULL,
  plan_id      BIGINT      NOT NULL,
  user_id      BIGINT      NOT NULL,
  checkin_date DATE        NOT NULL,
  note         VARCHAR(300) NULL,
  created_at   DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_checkin_task_date (task_id, checkin_date),
  KEY idx_checkin_user_date (user_id, checkin_date)
) ENGINE=InnoDB COMMENT='每日打卡：同一任务同一天唯一（幂等由数据库保证）';

CREATE TABLE audit_log (
  id          BIGINT      NOT NULL AUTO_INCREMENT,
  user_id     BIGINT      NULL COMMENT '系统事件可为 NULL',
  action      VARCHAR(40) NOT NULL COMMENT 'LOGIN/CREATE_SESSION/GENERATE_REPORT/PLAN_CHECKIN/...',
  target_type VARCHAR(30) NOT NULL,
  target_id   BIGINT      NULL,
  detail      VARCHAR(500) NULL,
  created_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_audit_user_time (user_id, created_at),
  KEY idx_audit_action_time (action, created_at)
) ENGINE=InnoDB COMMENT='审计日志：只追加不修改，管理端与会话关键写操作留痕';
