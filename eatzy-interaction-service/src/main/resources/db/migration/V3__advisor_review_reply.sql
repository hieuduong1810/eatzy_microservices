-- Eatzy Advisor: gắn đánh giá với quán và ghi nguồn câu trả lời.
ALTER TABLE reviews
    ADD COLUMN restaurant_id BIGINT NULL,
    ADD COLUMN replied_at DATETIME(6) NULL,
    ADD COLUMN reply_source VARCHAR(255) NULL,
    ADD COLUMN ai_draft_id BIGINT NULL;
CREATE INDEX idx_review_restaurant_created ON reviews (restaurant_id, created_at);
