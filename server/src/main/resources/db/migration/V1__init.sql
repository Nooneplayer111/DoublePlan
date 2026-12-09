CREATE TABLE users (
    id CHAR(36) NOT NULL,
    username VARCHAR(255) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_users_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE devices (
    id CHAR(36) NOT NULL,
    user_id CHAR(36) NOT NULL,
    display_name VARCHAR(255) NOT NULL,
    platform VARCHAR(32) NOT NULL,
    last_seen_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_devices_user (user_id),
    CONSTRAINT fk_devices_user FOREIGN KEY (user_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE auth_tokens (
    token_hash CHAR(64) NOT NULL,
    user_id CHAR(36) NOT NULL,
    expires_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (token_hash),
    KEY idx_auth_tokens_user (user_id),
    CONSTRAINT fk_auth_tokens_user FOREIGN KEY (user_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE todos (
    id CHAR(36) NOT NULL,
    user_id CHAR(36) NOT NULL,
    title VARCHAR(500) NOT NULL,
    note TEXT NULL,
    due_at TIMESTAMP(6) NULL,
    remind_at TIMESTAMP(6) NULL,
    completed_at TIMESTAMP(6) NULL,
    updated_at TIMESTAMP(6) NOT NULL,
    deleted_at TIMESTAMP(6) NULL,
    PRIMARY KEY (id),
    KEY idx_todos_user_updated (user_id, updated_at),
    CONSTRAINT fk_todos_user FOREIGN KEY (user_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE moments (
    id CHAR(36) NOT NULL,
    user_id CHAR(36) NOT NULL,
    device_id CHAR(36) NOT NULL,
    body TEXT NOT NULL,
    taken_at TIMESTAMP(6) NOT NULL,
    updated_at TIMESTAMP(6) NOT NULL,
    deleted_at TIMESTAMP(6) NULL,
    PRIMARY KEY (id),
    KEY idx_moments_user_updated (user_id, updated_at),
    CONSTRAINT fk_moments_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_moments_device FOREIGN KEY (device_id) REFERENCES devices (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE moment_assets (
    id CHAR(36) NOT NULL,
    moment_id CHAR(36) NOT NULL,
    device_id CHAR(36) NOT NULL,
    client_asset_id VARCHAR(255) NOT NULL,
    mime VARCHAR(255) NOT NULL,
    byte_size BIGINT NOT NULL,
    disk_path VARCHAR(512) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_moment_client_asset (moment_id, client_asset_id),
    KEY idx_moment_assets_moment (moment_id),
    CONSTRAINT fk_moment_assets_moment FOREIGN KEY (moment_id) REFERENCES moments (id),
    CONSTRAINT fk_moment_assets_device FOREIGN KEY (device_id) REFERENCES devices (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
