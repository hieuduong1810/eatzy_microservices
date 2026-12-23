-- Active document fields remain untouched. Existing approvals are captured as a labelled
-- legacy baseline on their first versioned edit, rather than inventing a reviewer/date.
ALTER TABLE driver_profiles
    ADD COLUMN active_kyc_revision_id BIGINT NULL,
    ADD COLUMN pending_kyc_revision_id BIGINT NULL,
    ADD COLUMN next_kyc_revision_number BIGINT NOT NULL DEFAULT 0;

CREATE TABLE driver_kyc_revisions (
    id BIGINT NOT NULL AUTO_INCREMENT,
    driver_profile_id BIGINT NOT NULL,
    revision_number BIGINT NOT NULL,
    base_revision_id BIGINT NULL,
    pending_profile_id BIGINT NULL,
    revision_status VARCHAR(16) NOT NULL,
    lock_version BIGINT NOT NULL,
    documents LONGTEXT NOT NULL,
    payload_schema INT NOT NULL,
    submitted_by BIGINT NULL,
    submitted_at DATETIME(6) NOT NULL,
    reviewed_by BIGINT NULL,
    reviewed_at DATETIME(6) NULL,
    review_reason VARCHAR(1000) NULL,
    review_source VARCHAR(24) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_driver_kyc_revision UNIQUE (driver_profile_id, revision_number),
    CONSTRAINT uk_driver_kyc_pending UNIQUE (pending_profile_id),
    CONSTRAINT fk_driver_kyc_profile FOREIGN KEY (driver_profile_id) REFERENCES driver_profiles (id) ON DELETE CASCADE,
    INDEX idx_driver_kyc_queue (revision_status, submitted_at, id)
) ENGINE=InnoDB;
