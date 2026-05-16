-- 论文质检任务表（首次部署时执行）
-- 使用 PostgreSQL，与 doc_ai_db 同库
CREATE TABLE IF NOT EXISTS paper_task (
    id                VARCHAR(64) PRIMARY KEY,
    file_name         VARCHAR(512) NOT NULL,
    minio_url         VARCHAR(1024) NOT NULL,
    status            VARCHAR(32) NOT NULL DEFAULT 'PENDING',
    result_json       TEXT,
    report_pdf_object VARCHAR(512),
    create_by         VARCHAR(128),
    stage             VARCHAR(32),
    progress          INTEGER,
    agent_status_json TEXT,
    create_time       TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_paper_task_create_by_time
    ON paper_task (create_by, create_time DESC);

COMMENT ON TABLE paper_task IS '论文查重/质检任务';
COMMENT ON COLUMN paper_task.minio_url IS 'MinIO 对象路径 object name';
COMMENT ON COLUMN paper_task.result_json IS '质检报告 JSON，见 PaperQualityReport';
COMMENT ON COLUMN paper_task.report_pdf_object IS '质检报告 PDF 在 MinIO 中的 object key';
COMMENT ON COLUMN paper_task.create_by IS '创建人登录标识（学号/工号），用于隔离个人质检历史';
COMMENT ON COLUMN paper_task.stage IS '多 Agent 阶段: UPLOADED/OCR/PLAGIARISM/LOGIC/COMPLIANCE/REVIEW/COMPLETED/FAILED';
COMMENT ON COLUMN paper_task.progress IS '整体进度 0-100';
COMMENT ON COLUMN paper_task.agent_status_json IS '各 Agent 状态 JSON';

-- 首次部署时在 doc_ai_db 中执行上述语句即可
