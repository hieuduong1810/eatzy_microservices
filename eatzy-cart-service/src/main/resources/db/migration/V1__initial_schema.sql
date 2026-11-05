-- Initial schema for NEW databases only.
-- Existing installations must pass schema/data preflight before an explicit baseline.
-- Never edit an applied migration; add the next version instead.

create table cart_item_options (cart_item_id bigint not null, cart_option_id bigint not null auto_increment, option_id bigint not null, primary key (cart_option_id)) engine=InnoDB;
create table cart_items (quantity integer not null, cart_id bigint not null, cart_item_id bigint not null auto_increment, dish_id bigint not null, primary key (cart_item_id)) engine=InnoDB;
create table carts (cart_id bigint not null auto_increment, created_at datetime(6), customer_id bigint not null, restaurant_id bigint not null, updated_at datetime(6), version bigint, primary key (cart_id)) engine=InnoDB;
create table event_outbox (attempts integer not null, published bit not null, id bigint not null auto_increment, next_attempt_at datetime(6), published_at datetime(6), topic varchar(80) not null, message_key varchar(120), payload_type varchar(180) not null, payload LONGTEXT not null, primary key (id)) engine=InnoDB;
alter table carts add constraint uk_cart_customer_restaurant unique (customer_id, restaurant_id);
create index idx_event_outbox_due on event_outbox (published, next_attempt_at);
alter table cart_item_options add constraint FKrkqjsm24carqadm4bamge81vl foreign key (cart_item_id) references cart_items (cart_item_id);
alter table cart_items add constraint FKpcttvuq4mxppo8sxggjtn5i2c foreign key (cart_id) references carts (cart_id);
