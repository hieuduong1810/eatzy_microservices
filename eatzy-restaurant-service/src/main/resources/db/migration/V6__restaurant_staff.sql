-- The accounts that work for a store beside its owner. The owner stays in restaurants.owner_id.
CREATE TABLE restaurant_staff (
    id BIGINT NOT NULL AUTO_INCREMENT,
    restaurant_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    role VARCHAR(20) NOT NULL,
    active BIT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    -- An account works for one store
    CONSTRAINT uk_restaurant_staff_user UNIQUE (user_id),
    CONSTRAINT fk_restaurant_staff_restaurant FOREIGN KEY (restaurant_id) REFERENCES restaurants (id) ON DELETE CASCADE
);
CREATE INDEX ix_restaurant_staff_restaurant ON restaurant_staff (restaurant_id);
