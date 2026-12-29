-- What the Advisor needs from real customers. Days and hours are local (Asia/Ho_Chi_Minh).

-- The first hour of a day at which a dish could no longer be ordered. Gone again when it is restocked that day.
CREATE TABLE dish_sold_out (
    day DATE NOT NULL,
    dish_id BIGINT NOT NULL,
    restaurant_id BIGINT NOT NULL,
    sold_out_hour INT NOT NULL,
    sold_out_at DATETIME(6) NOT NULL,
    PRIMARY KEY (day, dish_id)
);
CREATE INDEX ix_dso_rest ON dish_sold_out (restaurant_id, day);

-- How often customers opened the page of a store, also while it was closed.
CREATE TABLE store_view_hourly (
    restaurant_id BIGINT NOT NULL,
    day DATE NOT NULL,
    hour INT NOT NULL,
    is_open INT NOT NULL,
    views INT NOT NULL,
    PRIMARY KEY (restaurant_id, day, hour, is_open)
);

-- Portions that can still be cooked: orders on the way, and the dishes that share an ingredient.
CREATE INDEX ix_stock_res_state ON stock_reservations (state);
CREATE INDEX ix_dish_ing_ingredient ON dish_ingredients (ingredient_id);
