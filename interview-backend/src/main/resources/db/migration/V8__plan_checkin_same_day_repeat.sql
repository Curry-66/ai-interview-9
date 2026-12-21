-- 打卡规则调整（2026-12-21）：同一任务同一天可多次打卡，累计满 target_checkins 即完成，
-- 不再按「每天一次」限流；防刷改为目标次数上限（打卡行数 = checkin_count）。
-- 删除 V7 的同日唯一键；按项目约定不改旧迁移，规则变更走新迁移。
ALTER TABLE plan_checkin DROP INDEX uk_checkin_task_date;
