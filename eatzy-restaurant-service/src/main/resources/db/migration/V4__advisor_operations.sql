-- Eatzy Advisor: thuộc tính vận hành của món, nguyên liệu, định mức, kho, ca làm, giờ mở cửa, ngày nghỉ.
ALTER TABLE dishes
    ADD COLUMN cost_price DECIMAL(10,2) NULL,
    ADD COLUMN perishability VARCHAR(255) NULL,
    ADD COLUMN salvage_rate DECIMAL(3,2) NULL,
    ADD COLUMN batch_size INT NULL,
    ADD COLUMN max_daily_qty INT NULL,
    ADD COLUMN prep_time_minutes INT NULL,
    ADD COLUMN dish_type VARCHAR(255) NULL,
    ADD COLUMN active BIT(1) NULL,
    ADD COLUMN stock_updated_at DATETIME(6) NULL;

CREATE TABLE suppliers (
    id BIGINT NOT NULL AUTO_INCREMENT,
    lead_time_days INT NULL,
    name VARCHAR(255) NULL,
    note VARCHAR(255) NULL,
    order_cutoff_time VARCHAR(255) NULL,
    phone VARCHAR(255) NULL,
    restaurant_id BIGINT NULL,
    PRIMARY KEY (id),
    KEY ix_supplier_rest (restaurant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE ingredients (
    id BIGINT NOT NULL AUTO_INCREMENT,
    active BIT(1) NULL,
    min_order_qty INT NULL,
    name VARCHAR(255) NULL,
    pack_size INT NULL,
    restaurant_id BIGINT NULL,
    safety_days INT NULL,
    shelf_life_days INT NULL,
    supplier_id BIGINT NULL,
    unit VARCHAR(255) NULL,
    unit_cost DECIMAL(12,4) NULL,
    PRIMARY KEY (id),
    KEY ix_ing_rest (restaurant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE dish_ingredients (
    id BIGINT NOT NULL AUTO_INCREMENT,
    dish_id BIGINT NULL,
    ingredient_id BIGINT NULL,
    qty_per_portion DECIMAL(12,4) NULL,
    waste_pct DECIMAL(5,4) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_dish_ingredient (dish_id, ingredient_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE ingredient_stock (
    ingredient_id BIGINT NOT NULL,
    last_stocktake_at DATETIME(6) NULL,
    on_hand_qty DECIMAL(14,4) NULL,
    restaurant_id BIGINT NULL,
    updated_at DATETIME(6) NULL,
    PRIMARY KEY (ingredient_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE stock_transactions (
    id BIGINT NOT NULL AUTO_INCREMENT,
    created_by BIGINT NULL,
    ingredient_id BIGINT NULL,
    note VARCHAR(255) NULL,
    qty DECIMAL(14,4) NULL,
    restaurant_id BIGINT NULL,
    source_order_id BIGINT NULL,
    ts DATETIME(6) NULL,
    type ENUM('ADJUST','CONSUMPTION','RECEIPT','STOCKTAKE','WASTE') NULL,
    unit_cost DECIMAL(12,4) NULL,
    PRIMARY KEY (id),
    KEY ix_stx_rest_ing_ts (restaurant_id, ingredient_id, ts),
    KEY ix_stx_order (source_order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE opening_hours (
    id BIGINT NOT NULL AUTO_INCREMENT,
    close_time VARCHAR(255) NULL,
    day_of_week INT NULL,
    open_time VARCHAR(255) NULL,
    restaurant_id BIGINT NULL,
    seq INT NULL,
    PRIMARY KEY (id),
    KEY ix_oh_rest (restaurant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE restaurant_closures (
    id BIGINT NOT NULL AUTO_INCREMENT,
    closure_date DATE NULL,
    reason VARCHAR(255) NULL,
    restaurant_id BIGINT NULL,
    PRIMARY KEY (id),
    KEY ix_rc_rest (restaurant_id, closure_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE staff_shifts (
    id BIGINT NOT NULL AUTO_INCREMENT,
    day_of_week INT NULL,
    end_time VARCHAR(255) NULL,
    headcount INT NULL,
    hourly_wage DECIMAL(10,2) NULL,
    restaurant_id BIGINT NULL,
    role VARCHAR(255) NULL,
    start_time VARCHAR(255) NULL,
    PRIMARY KEY (id),
    KEY ix_ss_rest (restaurant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
