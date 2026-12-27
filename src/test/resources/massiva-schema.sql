CREATE DOMAIN unsigned AS BIGINT;
CREATE TABLE massiva_history (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    protocol BIGINT UNIQUE, assignment_id BIGINT UNIQUE,
    access_point_code VARCHAR(255) NOT NULL DEFAULT '', title VARCHAR(255) NOT NULL DEFAULT '',
    operator_email VARCHAR(255) NOT NULL DEFAULT '', affected_clients INT NOT NULL DEFAULT 0,
    status VARCHAR(20) NOT NULL DEFAULT 'aberta', opened_at DATETIME, event_identified_at DATETIME,
    expected_close_at DATETIME, closed_at DATETIME, auto_closed_without_clients TINYINT NOT NULL DEFAULT 0,
    close_description TEXT, closed_by VARCHAR(255), source VARCHAR(50), event_start_at DATETIME,
    infra_protocol BIGINT, infra_assignment_id BIGINT, identified_by VARCHAR(255), history_complete TINYINT,
    tipo_incidente VARCHAR(255), impacto VARCHAR(255), area VARCHAR(255), tecnologia VARCHAR(255),
    classificacao VARCHAR(255), cnl VARCHAR(255), classification_updated_by VARCHAR(255),
    classification_updated_at DATETIME, affected_verification_checked_at DATETIME, affected_verification_total INT,
    affected_verification_still_offline INT, affected_verification_still_degraded INT,
    affected_verification_by VARCHAR(255), updated_at DATETIME);
CREATE TABLE massiva_history_splitters (
    massiva_history_id BIGINT NOT NULL, splitter_code VARCHAR(255) NOT NULL, splitter_label VARCHAR(255),
    PRIMARY KEY (massiva_history_id, splitter_code));
CREATE TABLE massiva_affected_clients (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, massiva_history_id BIGINT NOT NULL, pppoe VARCHAR(255), contract_id BIGINT);
CREATE TABLE massiva_cascade_pending (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, kind VARCHAR(40) NOT NULL, origin_protocol BIGINT, target_protocol BIGINT,
    target_assignment_id BIGINT NOT NULL, description TEXT, mode VARCHAR(20), status VARCHAR(20) DEFAULT 'pendente',
    attempts INT NOT NULL DEFAULT 1, last_error VARCHAR(500), UNIQUE (kind, target_assignment_id));
CREATE TABLE gmud_massiva_links (gmud_protocol BIGINT, massiva_protocol BIGINT);
CREATE TABLE gmud_events (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, voalle_protocol BIGINT, event_type VARCHAR(50), actor VARCHAR(255),
    payload TEXT);
CREATE TABLE splitter_snapshots (splitter_code VARCHAR(255), captured_at DATETIME, usage_percent DECIMAL(6,2));
CREATE TABLE massiva_splitter_locks (
    splitter_code VARCHAR(190) PRIMARY KEY, owner_token VARCHAR(64) NOT NULL, owner_email VARCHAR(255),
    expires_at DATETIME NOT NULL);
CREATE TABLE assignment_clients (
    contract_id BIGINT, user_pppoe VARCHAR(255), finish_date DATETIME, origin VARCHAR(20), protocol_id VARCHAR(50));
CREATE TABLE event_suppressed_clients (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, event_type VARCHAR(20), event_protocol BIGINT, assignment_id BIGINT,
    contract_id BIGINT, pppoe VARCHAR(100), corporate_client TINYINT, blocked_by_protocol BIGINT,
    blocked_by_type VARCHAR(20), reason TEXT, finish_date DATETIME, created_at DATETIME, reincluded_at DATETIME,
    resolved_at DATETIME, resolved_reason VARCHAR(255), UNIQUE (event_type, event_protocol, contract_id));
