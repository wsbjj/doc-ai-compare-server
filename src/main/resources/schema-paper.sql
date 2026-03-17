-- 论文质检任务表（首次部署时执行）
-- 使用 PostgreSQL，与 doc_ai_db 同库
CREATE TABLE IF NOT EXISTS paper_task (
    id                VARCHAR(64) PRIMARY KEY,
    file_name         VARCHAR(512) NOT NULL,
    minio_url         VARCHAR(1024) NOT NULL,
    status            VARCHAR(32) NOT NULL DEFAULT 'PENDING',
    result_json       TEXT,
    stage             VARCHAR(32),
    progress          INTEGER,
    agent_status_json TEXT,
    create_time       TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

COMMENT ON TABLE paper_task IS '论文查重/质检任务';
COMMENT ON COLUMN paper_task.minio_url IS 'MinIO 对象路径 object name';
COMMENT ON COLUMN paper_task.result_json IS '质检报告 JSON，见 PaperQualityReport';
COMMENT ON COLUMN paper_task.stage IS '多 Agent 阶段: UPLOADED/OCR/PLAGIARISM/LOGIC/COMPLIANCE/REVIEW/COMPLETED/FAILED';
COMMENT ON COLUMN paper_task.progress IS '整体进度 0-100';
COMMENT ON COLUMN paper_task.agent_status_json IS '各 Agent 状态 JSON';

-- 首次部署时在 doc_ai_db 中执行上述语句即可
