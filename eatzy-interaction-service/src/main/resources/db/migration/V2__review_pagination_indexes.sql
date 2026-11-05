CREATE INDEX idx_review_customer_created ON reviews (customer_id, created_at, id);
CREATE INDEX idx_review_legacy_target_created ON reviews (review_target, target_name, created_at, id);
