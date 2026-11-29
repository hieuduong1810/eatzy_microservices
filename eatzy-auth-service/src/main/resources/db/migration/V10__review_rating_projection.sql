CREATE TABLE review_rating_projection (
    review_id BIGINT NOT NULL PRIMARY KEY,
    target_id BIGINT NOT NULL,
    revision BIGINT NOT NULL,
    rating INTEGER NULL,
    INDEX idx_rating_target (target_id, rating),
    CONSTRAINT ck_review_rating_value CHECK (rating IS NULL OR rating BETWEEN 1 AND 5),
    CONSTRAINT ck_review_rating_revision CHECK (revision >= 0)
) ENGINE=InnoDB;
