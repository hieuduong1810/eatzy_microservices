-- Eatzy Advisor: các mốc thời gian của đơn và lý do hủy/từ chối.
ALTER TABLE orders
    ADD COLUMN accepted_at DATETIME(6) NULL,
    ADD COLUMN ready_at DATETIME(6) NULL,
    ADD COLUMN picked_up_at DATETIME(6) NULL,
    ADD COLUMN rejected_at DATETIME(6) NULL,
    ADD COLUMN cancelled_at DATETIME(6) NULL,
    ADD COLUMN cancelled_by VARCHAR(255) NULL,
    ADD COLUMN rejection_code VARCHAR(255) NULL;
