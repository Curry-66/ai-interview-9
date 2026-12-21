-- 面试模式与专项加练分类（2026-12-21 新增业务流程）
-- mode: STANDARD（标准 5 题）/ QUICK（快速 3 题）/ STRESS（压力面：难题优先）/ SPECIAL（专项加练：同分类弱项题）
-- focus_category: 仅 SPECIAL 使用，取值 TECH / PROJECT / SCENARIO / BEHAVIOR
ALTER TABLE interview_session
  ADD COLUMN mode VARCHAR(16) NOT NULL DEFAULT 'STANDARD' AFTER position_name,
  ADD COLUMN focus_category VARCHAR(16) NULL AFTER mode;
