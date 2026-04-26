-- 手动执行：加速「我的对比记录」按用户 + 时间倒序查询
-- PostgreSQL
CREATE INDEX IF NOT EXISTS idx_doc_compare_log_create_by_create_time
    ON doc_compare_log (create_by, create_time DESC);
