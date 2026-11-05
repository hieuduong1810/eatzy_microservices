-- Initial schema for NEW databases only.
-- Existing installations must pass schema/data preflight before an explicit baseline.
-- Never edit an applied migration; add the next version instead.

create table order_payments (amount decimal(15,2), cancelled bit not null, settled bit not null, created_at datetime(6), customer_id bigint, driver_id bigint, expires_at datetime(6), order_id bigint not null, version bigint, provider_reference varchar(100), provider_transaction varchar(100), method varchar(255), payment_url TEXT, status varchar(255) not null, primary key (order_id)) engine=InnoDB;
create table payment_operations (created_at datetime(6) not null, order_id bigint not null, version bigint, payload_hash varchar(64) not null, operation_key varchar(160) not null, result_json TEXT not null, primary key (operation_key)) engine=InnoDB;
create table payment_settlement_review (order_id bigint not null, received_at datetime(6) not null, version bigint, status varchar(255) not null, event_json TEXT not null, primary key (order_id)) engine=InnoDB;
create table voucher_reservations (active bit not null, customer_id bigint not null, id bigint not null auto_increment, order_id bigint not null, voucher_id bigint not null, primary key (id)) engine=InnoDB;
create table voucher_restaurant (restaurant_id bigint, voucher_id bigint not null) engine=InnoDB;
create table vouchers (active bit, discount_value decimal(10,2), max_discount_amount decimal(10,2), min_order_value decimal(10,2), remaining_quantity integer, total_quantity integer, usage_limit_per_user integer, end_date datetime(6), id bigint not null auto_increment, start_date datetime(6), version bigint, code varchar(100) not null, description TEXT, discount_type varchar(255), primary key (id)) engine=InnoDB;
create table wallet_transactions (amount decimal(15,2), balance_after decimal(15,2), created_at datetime(6), id bigint not null auto_increment, order_id bigint, transaction_date datetime(6), wallet_id bigint, description TEXT, status varchar(255), transaction_type enum ('COD_RECEIVED','COMMISSION_PAID','DELIVERY_EARNING','DEPOSIT','DEPOSIT_VNPAY','PAYMENT','PAYMENT_RECEIVED','REFUND','RESTAURANT_EARNING','VNPAY_RECEIVED','WITHDRAWAL'), primary key (id)) engine=InnoDB;
create table wallets (balance decimal(15,2), id bigint not null auto_increment, user_id bigint not null, primary key (id)) engine=InnoDB;
alter table order_payments add constraint uk_order_payment_provider_ref unique (provider_reference);
alter table order_payments add constraint UK8te08ov136isyt62dg29a8gm0 unique (provider_transaction);
create index idx_payment_operation_order on payment_operations (order_id);
create index idx_voucher_customer_active on voucher_reservations (voucher_id, customer_id, active);
alter table voucher_reservations add constraint uk_voucher_order unique (order_id, voucher_id);
alter table vouchers add constraint UK30ftp2biebbvpik8e49wlmady unique (code);
alter table wallets add constraint UKsswfdl9fq40xlkove1y5kc7kv unique (user_id);
alter table voucher_restaurant add constraint FKggh4ifcd7jch3ma0hveygrtfl foreign key (voucher_id) references vouchers (id);
alter table wallet_transactions add constraint FK8seu7b87ifqi09ghhssusmb0x foreign key (wallet_id) references wallets (id);
