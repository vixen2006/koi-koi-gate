ALTER TABLE decision_logs
    ALTER COLUMN session_id DROP NOT NULL;

CREATE INDEX decision_logs_identity_retention_idx
    ON decision_logs (timestamp ASC, decision_id ASC)
    WHERE client_ip IS NOT NULL OR session_id IS NOT NULL OR api_key_id IS NOT NULL;
