-- 为已有 paper_task 表增加多 Agent 进度字段（已有库执行一次即可）
-- 若表是新建的，请用 schema-paper.sql，无需执行本文件。

ALTER TABLE paper_task
    ADD COLUMN IF NOT EXISTS stage VARCHAR(32),
    ADD COLUMN IF NOT EXISTS progress INTEGER,
    ADD COLUMN IF NOT EXISTS agent_status_json TEXT;

COMMENT ON COLUMN paper_task.stage IS '多 Agent 阶段: UPLOADED/OCR/PLAGIARISM/LOGIC/COMPLIANCE/REVIEW/COMPLETED/FAILED';
COMMENT ON COLUMN paper_task.progress IS '整体进度 0-100';
COMMENT ON COLUMN paper_task.agent_status_json IS '各 Agent 状态 JSON';
