-- 为已有 paper_task 表增加多 Agent 进度字段（已有库执行一次即可）
-- 若表是新建的，请用 schema-paper.sql，无需执行本文件。

ALTER TABLE paper_task
    ADD COLUMN IF NOT EXISTS stage VARCHAR(32),
    ADD COLUMN IF NOT EXISTS progress INTEGER,
    ADD COLUMN IF NOT EXISTS agent_status_json TEXT,
    ADD COLUMN IF NOT EXISTS create_by VARCHAR(128),
    ADD COLUMN IF NOT EXISTS report_pdf_object VARCHAR(512);

CREATE INDEX IF NOT EXISTS idx_paper_task_create_by_time
    ON paper_task (create_by, create_time DESC);

COMMENT ON COLUMN paper_task.stage IS '多 Agent 阶段: UPLOADED/OCR/PLAGIARISM/LOGIC/COMPLIANCE/REVIEW/COMPLETED/FAILED';
COMMENT ON COLUMN paper_task.progress IS '整体进度 0-100';
COMMENT ON COLUMN paper_task.agent_status_json IS '各 Agent 状态 JSON';
COMMENT ON COLUMN paper_task.create_by IS '创建人登录标识（学号/工号），用于隔离个人质检历史';
COMMENT ON COLUMN paper_task.report_pdf_object IS '质检报告 PDF 在 MinIO 中的 object key';
