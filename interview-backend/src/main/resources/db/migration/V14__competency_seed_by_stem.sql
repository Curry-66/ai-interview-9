-- V13 按自增题目 ID 标注在不同库中会因 ID 漂移错位；V14 改按岗位 1 的题干特征稳定标注。
-- 只增不改：不修改已应用的 V13，新增迁移覆盖岗位 1 的能力项与变式组。
UPDATE question SET competency_code='DB-INDEX',      variant_group='BPLUS-TREE'    WHERE position_id=1 AND deleted=0 AND stem LIKE '%InnoDB%';
UPDATE question SET competency_code='TEAM-DELIVERY', variant_group='PROJECT-INTRO' WHERE position_id=1 AND deleted=0 AND stem LIKE '%介绍一个你做过的后端项目%';
UPDATE question SET competency_code='TROUBLESHOOT',  variant_group='LATENCY'       WHERE position_id=1 AND deleted=0 AND stem LIKE '%响应时间突然%';
UPDATE question SET competency_code='TEAM-DELIVERY', variant_group='DISAGREEMENT'  WHERE position_id=1 AND deleted=0 AND stem LIKE '%技术方案上产生分歧%';
UPDATE question SET competency_code='DB-INDEX',      variant_group='TXN-ISOLATION' WHERE position_id=1 AND deleted=0 AND stem LIKE '%事务的隔离级别%';
UPDATE question SET competency_code='DB-INDEX',      variant_group='GAP-LOCK'      WHERE position_id=1 AND deleted=0 AND stem LIKE '%间隙锁%';
UPDATE question SET competency_code='SPRING-JVM',    variant_group='TXN-FALLBACK'  WHERE position_id=1 AND deleted=0 AND stem LIKE '%@Transactional%';
UPDATE question SET competency_code='SPRING-JVM',    variant_group='JVM-GC'        WHERE position_id=1 AND deleted=0 AND stem LIKE '%分代垃圾回收%';
UPDATE question SET competency_code='SPRING-JVM',    variant_group='IDEMPOTENCY'   WHERE position_id=1 AND deleted=0 AND stem LIKE '%接口幂等性%';
UPDATE question SET competency_code='TROUBLESHOOT',  variant_group='MQ-LOSSLESS'   WHERE position_id=1 AND deleted=0 AND stem LIKE '%消息队列如何保证消息不丢%';
UPDATE question SET competency_code='TROUBLESHOOT',  variant_group='FULL-GC'       WHERE position_id=1 AND deleted=0 AND stem LIKE '%频繁 Full GC%';
UPDATE question SET competency_code='TROUBLESHOOT',  variant_group='COUPON-FLOOD'  WHERE position_id=1 AND deleted=0 AND stem LIKE '%优惠券发放接口%';
UPDATE question SET competency_code='DB-INDEX',      variant_group='SHARDING'      WHERE position_id=1 AND deleted=0 AND stem LIKE '%读写分离%';
UPDATE question SET competency_code='TEAM-DELIVERY', variant_group='INCIDENT'      WHERE position_id=1 AND deleted=0 AND stem LIKE '%线上事故%';
UPDATE question SET competency_code='TEAM-DELIVERY', variant_group='GROWTH'        WHERE position_id=1 AND deleted=0 AND stem LIKE '%技术成长计划%';
