CREATE TABLE decision_logs (
    decision_id UUID PRIMARY KEY,
    timestamp TIMESTAMPTZ NOT NULL,
    client_ip VARCHAR(64),
    session_id VARCHAR(64) NOT NULL,
    api_key_id VARCHAR(64),
    bot_score DOUBLE PRECISION NOT NULL CHECK (bot_score BETWEEN 0 AND 1),
    verdict VARCHAR(16) NOT NULL CHECK (verdict IN ('PASS', 'CHALLENGE', 'BLOCK', 'THROTTLE')),
    top_reasons JSONB NOT NULL,
    decider VARCHAR(20) NOT NULL CHECK (decider IN ('RULES', 'MODEL', 'MODEL_FALLBACK', 'API_KEY')),
    model_version VARCHAR(100)
);

CREATE INDEX decision_logs_timestamp_idx ON decision_logs (timestamp DESC);
