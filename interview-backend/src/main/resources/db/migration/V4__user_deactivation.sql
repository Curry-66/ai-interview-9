-- V4 用户注销支持：软删标记，历史会话/报告保留（历史不可变红线），仅登录入口关闭
ALTER TABLE sys_user
    ADD COLUMN deleted TINYINT NOT NULL DEFAULT 0 COMMENT '0=正常 1=已注销（软删）' AFTER role;
