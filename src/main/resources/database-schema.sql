-- Complete PostgreSQL schema for doc-ai-compare-server.
-- Target: PostgreSQL 14+ with pgvector installed.
--
-- Run manually on the target database, for example:
-- psql -h 192.168.4.206 -p 5432 -U postgres -d doc_ai_db -f src/main/resources/database-schema.sql

CREATE EXTENSION IF NOT EXISTS vector;
CREATE EXTENSION IF NOT EXISTS hstore;
CREATE EXTENSION IF NOT EXISTS "uuid-ossp";

CREATE TABLE IF NOT EXISTS doc_file_record (
    id VARCHAR(36) PRIMARY KEY,
    file_name VARCHAR(255) NOT NULL,
    file_type VARCHAR(50),
    file_hash VARCHAR(32) NOT NULL,
    storage_path VARCHAR(500) NOT NULL,
    chunk_count INTEGER DEFAULT 0,
    status VARCHAR(32) NOT NULL DEFAULT 'READY',
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_doc_file_record_file_hash
    ON doc_file_record (file_hash);

CREATE INDEX IF NOT EXISTS idx_doc_file_record_create_time
    ON doc_file_record (create_time);

COMMENT ON TABLE doc_file_record IS 'Knowledge-base source file records';
COMMENT ON COLUMN doc_file_record.file_hash IS 'MD5 hash used for deduplication';
COMMENT ON COLUMN doc_file_record.storage_path IS 'MinIO object key';
COMMENT ON COLUMN doc_file_record.status IS 'PROCESSING / READY / FAILED';

CREATE TABLE IF NOT EXISTS doc_compare_log (
    id BIGSERIAL PRIMARY KEY,
    base_doc_id VARCHAR(36) NOT NULL,
    compare_doc_id VARCHAR(36) NOT NULL,
    similarity DECIMAL(5,4),
    risk_level VARCHAR(10),
    result_summary TEXT,
    process_time_ms INTEGER,
    token_usage INTEGER,
    saved_man_hours DECIMAL(6,2),
    create_by VARCHAR(64),
    base_file_name VARCHAR(512),
    compare_file_name VARCHAR(512),
    report_pdf_object VARCHAR(512),
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_doc_compare_log_base_doc
    ON doc_compare_log (base_doc_id);

CREATE INDEX IF NOT EXISTS idx_doc_compare_log_compare_doc
    ON doc_compare_log (compare_doc_id);

CREATE INDEX IF NOT EXISTS idx_doc_compare_log_create_time
    ON doc_compare_log (create_time);

CREATE INDEX IF NOT EXISTS idx_doc_compare_log_risk_level
    ON doc_compare_log (risk_level);

CREATE INDEX IF NOT EXISTS idx_doc_compare_log_create_by_create_time
    ON doc_compare_log (create_by, create_time DESC);

COMMENT ON TABLE doc_compare_log IS 'Document comparison history';
COMMENT ON COLUMN doc_compare_log.report_pdf_object IS 'Comparison report PDF object key in MinIO';

CREATE TABLE IF NOT EXISTS paper_task (
    id VARCHAR(64) PRIMARY KEY,
    file_name VARCHAR(512) NOT NULL,
    minio_url VARCHAR(1024) NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'PENDING',
    result_json TEXT,
    report_pdf_object VARCHAR(512),
    create_by VARCHAR(128),
    stage VARCHAR(32),
    progress INTEGER,
    agent_status_json TEXT,
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_paper_task_create_by_time
    ON paper_task (create_by, create_time DESC);

COMMENT ON TABLE paper_task IS 'Paper review / quality-check tasks';
COMMENT ON COLUMN paper_task.minio_url IS 'MinIO object key';
COMMENT ON COLUMN paper_task.result_json IS 'Serialized PaperQualityReport JSON';
COMMENT ON COLUMN paper_task.report_pdf_object IS 'Paper report PDF object key in MinIO';
COMMENT ON COLUMN paper_task.create_by IS 'Login id used to isolate personal task history';
COMMENT ON COLUMN paper_task.stage IS 'UPLOADED / OCR / PLAGIARISM / LOGIC / COMPLIANCE / REVIEW / COMPLETED / FAILED';
COMMENT ON COLUMN paper_task.progress IS 'Overall progress, 0-100';
COMMENT ON COLUMN paper_task.agent_status_json IS 'Per-agent status JSON';

CREATE TABLE IF NOT EXISTS agency_agent_chat_session (
    id VARCHAR(64) PRIMARY KEY,
    create_by VARCHAR(128) NOT NULL,
    title VARCHAR(255) NOT NULL,
    route_mode VARCHAR(16) NOT NULL,
    display_name VARCHAR(255) NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'RUNNING',
    summary TEXT,
    turn_count INTEGER NOT NULL DEFAULT 0,
    create_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS agency_agent_chat_turn (
    id VARCHAR(64) PRIMARY KEY,
    session_id VARCHAR(64) NOT NULL REFERENCES agency_agent_chat_session (id) ON DELETE CASCADE,
    create_by VARCHAR(128) NOT NULL,
    turn_index INTEGER NOT NULL,
    user_message TEXT,
    assistant_message TEXT,
    attachments_json TEXT,
    route_mode VARCHAR(16) NOT NULL,
    display_name VARCHAR(255) NOT NULL,
    manual_agent_id VARCHAR(255),
    manual_agent_name VARCHAR(255),
    manual_department_name VARCHAR(255),
    auto_route_agent_id VARCHAR(255),
    auto_route_agent_name VARCHAR(255),
    auto_route_department_name VARCHAR(255),
    status VARCHAR(32) NOT NULL DEFAULT 'RUNNING',
    error_message TEXT,
    create_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_agency_agent_chat_turn_session_index UNIQUE (session_id, turn_index)
);

CREATE INDEX IF NOT EXISTS idx_agency_agent_chat_session_owner_time
    ON agency_agent_chat_session (create_by, update_time DESC);

CREATE INDEX IF NOT EXISTS idx_agency_agent_chat_turn_session_time
    ON agency_agent_chat_turn (session_id, turn_index ASC);

CREATE INDEX IF NOT EXISTS idx_agency_agent_chat_turn_owner_time
    ON agency_agent_chat_turn (create_by, create_time DESC);

COMMENT ON TABLE agency_agent_chat_session IS 'Agency agent chat sessions';
COMMENT ON TABLE agency_agent_chat_turn IS 'Agency agent chat turns';
COMMENT ON COLUMN agency_agent_chat_session.create_by IS 'Login id used to isolate personal agent history';
COMMENT ON COLUMN agency_agent_chat_session.route_mode IS 'MANUAL / AUTO';
COMMENT ON COLUMN agency_agent_chat_turn.route_mode IS 'MANUAL / AUTO';
COMMENT ON COLUMN agency_agent_chat_turn.auto_route_agent_id IS 'Agent matched by automatic routing';

-- This matches Spring AI PgVectorStore 1.0.3 defaults.
-- The application can also create this table automatically when
-- spring.ai.vectorstore.pgvector.initialize-schema=true.
CREATE TABLE IF NOT EXISTS vector_store (
    id uuid DEFAULT uuid_generate_v4() PRIMARY KEY,
    content text,
    metadata json,
    embedding vector(1024)
);

CREATE INDEX IF NOT EXISTS spring_ai_vector_index
    ON vector_store USING HNSW (embedding vector_cosine_ops);

COMMENT ON TABLE vector_store IS 'Spring AI pgvector document embeddings';
