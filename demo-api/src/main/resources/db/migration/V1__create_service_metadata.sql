CREATE TABLE service_metadata (
    key VARCHAR(100) PRIMARY KEY,
    value VARCHAR(255) NOT NULL
);

INSERT INTO service_metadata (key, value)
VALUES ('database_status', 'ready');
