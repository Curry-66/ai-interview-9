-- 登录态持久化（2026-12-23）：token 落库，服务重启不再全体掉线，支持多实例部署。
-- 语义不变：token=UUID、24h 过期、登出/改密/注销即删行；过期行由定时任务清理。
CREATE TABLE auth_token (
  token      VARCHAR(64)  NOT NULL,
  user_id    BIGINT       NOT NULL,
  expires_at DATETIME     NOT NULL,
  created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (token),
  KEY idx_token_user (user_id),
  KEY idx_token_expires (expires_at)
) ENGINE=InnoDB COMMENT='登录凭据：Bearer token 与用户绑定，过期/撤销即删行';
