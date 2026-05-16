-- Agent 工作台聊天历史（当前用户隔离）
-- PostgreSQL；已有库手动执行一次。

CREATE TABLE IF NOT EXISTS agency_agent_chat_session (
    id           VARCHAR(64) PRIMARY KEY,
    create_by    VARCHAR(128) NOT NULL,
    title        VARCHAR(255) NOT NULL,
    route_mode   VARCHAR(16) NOT NULL,
    display_name VARCHAR(255) NOT NULL,
    status       VARCHAR(32) NOT NULL DEFAULT 'RUNNING',
    summary      TEXT,
    turn_count   INTEGER NOT NULL DEFAULT 0,
    create_time  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS agency_agent_chat_turn (
    id                         VARCHAR(64) PRIMARY KEY,
    session_id                 VARCHAR(64) NOT NULL REFERENCES agency_agent_chat_session(id) ON DELETE CASCADE,
    create_by                  VARCHAR(128) NOT NULL,
    turn_index                 INTEGER NOT NULL,
    user_message               TEXT,
    assistant_message          TEXT,
    attachments_json           TEXT,
    route_mode                 VARCHAR(16) NOT NULL,
    display_name               VARCHAR(255) NOT NULL,
    manual_agent_id            VARCHAR(255),
    manual_agent_name          VARCHAR(255),
    manual_department_name     VARCHAR(255),
    auto_route_agent_id        VARCHAR(255),
    auto_route_agent_name      VARCHAR(255),
    auto_route_department_name VARCHAR(255),
    status                     VARCHAR(32) NOT NULL DEFAULT 'RUNNING',
    error_message              TEXT,
    create_time                TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time                TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_agency_agent_chat_turn_session_index UNIQUE (session_id, turn_index)
);

CREATE INDEX IF NOT EXISTS idx_agency_agent_chat_session_owner_time
    ON agency_agent_chat_session (create_by, update_time DESC);

CREATE INDEX IF NOT EXISTS idx_agency_agent_chat_turn_session_time
    ON agency_agent_chat_turn (session_id, turn_index ASC);

CREATE INDEX IF NOT EXISTS idx_agency_agent_chat_turn_owner_time
    ON agency_agent_chat_turn (create_by, create_time DESC);

COMMENT ON TABLE agency_agent_chat_session IS 'Agent 工作台聊天会话';
COMMENT ON TABLE agency_agent_chat_turn IS 'Agent 工作台聊天回合';
COMMENT ON COLUMN agency_agent_chat_session.create_by IS '登录标识（学号/工号），用于隔离个人 Agent 历史';
COMMENT ON COLUMN agency_agent_chat_session.route_mode IS '最近一次运行模式：MANUAL/AUTO';
COMMENT ON COLUMN agency_agent_chat_session.display_name IS '前端展示名称：手动为 Agent 名，自动为自动路由模式';
COMMENT ON COLUMN agency_agent_chat_turn.route_mode IS '本回合运行模式：MANUAL/AUTO';
COMMENT ON COLUMN agency_agent_chat_turn.display_name IS '前端展示名称：手动为 Agent 名，自动为自动路由模式';
COMMENT ON COLUMN agency_agent_chat_turn.auto_route_agent_id IS '自动路由实际命中的 Agent，仅后端排查使用';
