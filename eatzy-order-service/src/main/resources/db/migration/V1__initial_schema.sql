-- Initial schema for NEW databases only.
-- Existing installations must pass schema/data preflight before an explicit baseline.
-- Never edit an applied migration; add the next version instead.

create table order_earnings_summary (delivery_fee decimal(10,2), driver_commission_amount decimal(10,2), driver_commission_rate decimal(5,2), driver_net_earning decimal(10,2), order_subtotal decimal(10,2), platform_total_earning decimal(10,2), platform_voucher_cost decimal(10,2), restaurant_commission_amount decimal(10,2), restaurant_commission_rate decimal(5,2), restaurant_net_earning decimal(10,2), driver_id bigint, id bigint not null auto_increment, order_id bigint, recorded_at datetime(6), restaurant_id bigint, primary key (id)) engine=InnoDB;
create table order_item_options (price_at_purchase decimal(10,2), id bigint not null auto_increment, menu_option_id bigint, order_item_id bigint, option_name varchar(255), primary key (id)) engine=InnoDB;
create table order_items (price_at_purchase decimal(10,2), quantity integer, unit_price_snapshot decimal(10,2), dish_id bigint, id bigint not null auto_increment, order_id bigint, dish_name_snapshot varchar(255), primary key (id)) engine=InnoDB;
create table order_operations (attempts integer not null, next_attempt_at datetime(6), order_id bigint not null, version bigint, action varchar(32) not null, state varchar(32) not null, id varchar(160) not null, last_error varchar(200), payload LONGTEXT not null, primary key (id)) engine=InnoDB;
create table order_outbox (attempts integer not null, published bit not null, id bigint not null auto_increment, next_attempt_at datetime(6), published_at datetime(6), topic varchar(80) not null, message_key varchar(120), payload_type varchar(180) not null, payload LONGTEXT not null, primary key (id)) engine=InnoDB;
create table orders (delivery_fee decimal(10,2), delivery_latitude decimal(10,8), delivery_longitude decimal(11,8), discount_amount decimal(10,2), distance_snapshot decimal(10,2), driver_earning_snapshot decimal(10,2), restaurant_earning_snapshot decimal(10,2), subtotal decimal(10,2), total_amount decimal(10,2), assigned_at datetime(6), created_at datetime(6), customer_id bigint, delivered_at datetime(6), driver_id bigint, id bigint not null auto_increment, preparing_at datetime(6), restaurant_id bigint, restaurant_owner_id bigint, version bigint, request_fingerprint varchar(64), request_key varchar(100), active_operation varchar(160), cancellation_reason TEXT, customer_name_snapshot varchar(255), customer_phone_snapshot varchar(255), delivery_address TEXT, order_status varchar(255), payment_method varchar(255), payment_status varchar(255), payment_url TEXT, restaurant_name_snapshot varchar(255), special_instructions TEXT, workflow_status varchar(255), primary key (id)) engine=InnoDB;
create table voucher_order (order_id bigint not null, voucher_id bigint) engine=InnoDB;
alter table order_earnings_summary add constraint UKoxkymacnv49sgovjqpo88hy2p unique (order_id);
create index idx_order_operation_due on order_operations (state, next_attempt_at);
create index idx_order_outbox_due on order_outbox (published, next_attempt_at);
create index idx_order_customer_created on orders (customer_id, created_at);
create index idx_order_restaurant_status on orders (restaurant_id, order_status, created_at);
create index idx_order_driver_status on orders (driver_id, order_status);
create index idx_order_cleanup on orders (order_status, created_at);
alter table orders add constraint uk_order_request unique (customer_id, request_key);
alter table order_earnings_summary add constraint FKce1it8cnckqgaymx28ypp52aw foreign key (order_id) references orders (id);
alter table order_item_options add constraint FKoxx4p9r1asmwop4wuynr6t0g6 foreign key (order_item_id) references order_items (id);
alter table order_items add constraint FKbioxgbv59vetrxe0ejfubep1w foreign key (order_id) references orders (id);
alter table voucher_order add constraint FKd7f74paunm85bbug2aidesuug foreign key (order_id) references orders (id);
