-- SQL remains authoritative. Keep one versioned delivery intent per driver user, including
-- offline/delete tombstones, so delayed Redis writes cannot restore an older online state.
ALTER TABLE driver_profiles ADD COLUMN geo_projection_sequence BIGINT NOT NULL DEFAULT 0;
CREATE TABLE driver_geo_projections (
    user_id BIGINT NOT NULL PRIMARY KEY,
    projection_version VARCHAR(39) NOT NULL,
    online BIT NOT NULL,
    latitude DECIMAL(10,8) NULL,
    longitude DECIMAL(11,8) NULL,
    observed_at DATETIME(6) NOT NULL,
    published BIT NOT NULL,
    next_attempt_at DATETIME(6) NOT NULL,
    INDEX idx_driver_geo_due (published,next_attempt_at,user_id)
) ENGINE=InnoDB;
