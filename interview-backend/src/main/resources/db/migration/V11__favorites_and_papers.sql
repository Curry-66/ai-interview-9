-- 收藏夹与自建套卷（2026-12-23 第四条业务流程）
-- 收藏题目 → 按分类/难度自组练习卷 → 用 PAPER 模式按卷内固定题序发起面试。
CREATE TABLE question_favorite (
  id          BIGINT      NOT NULL AUTO_INCREMENT,
  user_id     BIGINT      NOT NULL,
  question_id BIGINT      NOT NULL,
  note        VARCHAR(300) NULL,
  created_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_fav_user_question (user_id, question_id),
  KEY idx_fav_user_time (user_id, created_at)
) ENGINE=InnoDB COMMENT='题目收藏：用户手动收藏的好题/错题';

CREATE TABLE custom_paper (
  id          BIGINT      NOT NULL AUTO_INCREMENT,
  user_id     BIGINT      NOT NULL,
  position_id BIGINT      NOT NULL,
  title       VARCHAR(80) NOT NULL,
  description VARCHAR(300) NULL,
  created_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_paper_user_time (user_id, created_at)
) ENGINE=InnoDB COMMENT='自建套卷：练习者按岗位自组题单';

CREATE TABLE custom_paper_item (
  id          BIGINT NOT NULL AUTO_INCREMENT,
  paper_id    BIGINT NOT NULL,
  question_id BIGINT NOT NULL,
  sort_order  INT    NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  UNIQUE KEY uk_paper_question (paper_id, question_id),
  KEY idx_paper_item_order (paper_id, sort_order)
) ENGINE=InnoDB COMMENT='套卷题目：固定题序，历史会话按题单快照不受后续编辑影响';

ALTER TABLE interview_session
  ADD COLUMN paper_id BIGINT NULL AFTER focus_category,
  ADD COLUMN jd_matched TINYINT(1) NOT NULL DEFAULT 0 AFTER paper_id;
