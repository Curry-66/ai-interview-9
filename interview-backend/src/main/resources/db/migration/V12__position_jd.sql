-- JD 匹配定制组卷（2026-12-23 第五条业务流程）
-- 管理员录入岗位 JD → 服务端提取关键词与权重 → 按关键词命中题干加权抽题（JD_MATCH 模式）。
CREATE TABLE position_jd (
  id           BIGINT      NOT NULL AUTO_INCREMENT,
  position_id  BIGINT      NOT NULL,
  jd_text      TEXT        NOT NULL COMMENT '岗位 JD 原文',
  keywords_json TEXT       NULL COMMENT '提取出的关键词与权重 JSON 快照',
  created_at   DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at   DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_jd_position (position_id)
) ENGINE=InnoDB COMMENT='岗位 JD：JD 定向组卷的关键词来源';

CREATE TABLE position_keyword (
  id          BIGINT        NOT NULL AUTO_INCREMENT,
  position_id BIGINT        NOT NULL,
  keyword     VARCHAR(40)   NOT NULL,
  weight      DECIMAL(4,2)  NOT NULL DEFAULT 1.00 COMMENT '关键词权重（词频归一化 + 技术词典加权）',
  PRIMARY KEY (id),
  UNIQUE KEY uk_kw_position_word (position_id, keyword),
  KEY idx_kw_position_weight (position_id, weight)
) ENGINE=InnoDB COMMENT='JD 关键词：按权重参与题干匹配打分';
