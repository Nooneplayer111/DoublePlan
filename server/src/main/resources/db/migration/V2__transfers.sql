CREATE TABLE transfers (
    id CHAR(36) NOT NULL,
    user_id CHAR(36) NOT NULL,
    sender_device_id CHAR(36) NOT NULL,
    original_name VARCHAR(255) NOT NULL,
    mime VARCHAR(255) NOT NULL,
    byte_size BIGINT NOT NULL,
    disk_path VARCHAR(512) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_transfers_user_created (user_id, created_at),
    CONSTRAINT fk_transfers_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_transfers_device FOREIGN KEY (sender_device_id) REFERENCES devices (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

ALTER TABLE moment_assets
    ADD COLUMN transfer_id CHAR(36) NULL,
    ADD KEY idx_moment_assets_transfer (transfer_id),
    ADD CONSTRAINT fk_moment_assets_transfer FOREIGN KEY (transfer_id) REFERENCES transfers (id);
