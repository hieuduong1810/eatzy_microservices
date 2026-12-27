-- Pictures of restaurants, dishes and driver documents. Each has an address that cannot be guessed.
CREATE TABLE media_files (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    owner_id BIGINT NULL,
    folder VARCHAR(100) NOT NULL,
    content_type VARCHAR(32) NOT NULL,
    size_bytes INT NOT NULL,
    content MEDIUMBLOB NOT NULL,
    created_at DATETIME(6) NOT NULL,
    INDEX idx_media_owner (owner_id, created_at),
    CONSTRAINT fk_media_owner FOREIGN KEY (owner_id) REFERENCES users (id) ON DELETE SET NULL
) ENGINE=InnoDB;

-- One open request per account; the row goes away as soon as the password was changed.
CREATE TABLE password_resets (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    code_hash VARCHAR(100) NOT NULL,
    failed_attempts INT NOT NULL DEFAULT 0,
    expires_at DATETIME(6) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    CONSTRAINT uk_password_reset_user UNIQUE (user_id),
    CONSTRAINT fk_password_reset_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB;

-- challenge_id points at email_verifications (VERIFY) or at password_resets (RESET).
ALTER TABLE otp_deliveries ADD COLUMN purpose VARCHAR(16) NOT NULL DEFAULT 'VERIFY';
