-- Eatzy Advisor: voucher theo món, khung giờ, thứ trong tuần và nguồn tạo.
ALTER TABLE vouchers
    ADD COLUMN dish_id BIGINT NULL,
    ADD COLUMN start_hour INT NULL,
    ADD COLUMN end_hour INT NULL,
    ADD COLUMN days_of_week VARCHAR(255) NULL,
    ADD COLUMN source VARCHAR(255) NULL;
