-- P4 分类校正：“MySQL 慢查询排查”属于技术知识（TECH），不是场景题知识。
-- V15 的通用主题关键词规则把它误分到 SCENARIO，会让 TECH 题检索丢失该条目；迁移只增不改，以 V16 修正。
UPDATE knowledge_item
SET category = 'TECH'
WHERE kb_code = 'KB-002' AND topic LIKE '%慢查询%';
