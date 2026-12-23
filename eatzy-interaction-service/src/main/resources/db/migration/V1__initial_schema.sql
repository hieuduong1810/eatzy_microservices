-- Initial schema for NEW databases only.
-- Existing installations must pass schema/data preflight before an explicit baseline.
-- Never edit an applied migration; add the next version instead.

create table event_outbox (attempts integer not null, published bit not null, id bigint not null auto_increment, next_attempt_at datetime(6), published_at datetime(6), topic varchar(80) not null, message_key varchar(120), payload_type varchar(180) not null, payload LONGTEXT not null, primary key (id)) engine=InnoDB;
create table favorites (customer_id bigint not null, id bigint not null auto_increment, restaurant_id bigint not null, primary key (id)) engine=InnoDB;
create table reviews (rating integer, created_at datetime(6), customer_id bigint not null, id bigint not null auto_increment, order_id bigint not null, target_id bigint, version bigint, comment TEXT, reply TEXT, review_target varchar(255), target_name varchar(255), primary key (id)) engine=InnoDB;
create table scoring_inbox (received_at datetime(6), version bigint, id varchar(64) not null, primary key (id)) engine=InnoDB;
create table user_restaurant_scores (score integer not null, id bigint not null auto_increment, last_updated datetime(6), restaurant_id bigint not null, user_id bigint not null, primary key (id)) engine=InnoDB;
create table user_type_scores (score integer not null, id bigint not null auto_increment, last_updated datetime(6), restaurant_type_id bigint not null, user_id bigint not null, primary key (id)) engine=InnoDB;
create index idx_event_outbox_due on event_outbox (published, next_attempt_at);
alter table favorites add constraint uk_favorite_customer_restaurant unique (customer_id, restaurant_id);
create index idx_review_target on reviews (review_target, target_id, created_at);
alter table reviews add constraint uk_review_order_target unique (order_id, review_target);
alter table user_restaurant_scores add constraint UKl50quwfmpknmomkxkapthvals unique (user_id, restaurant_id);
alter table user_type_scores add constraint UK15neru8d023sevfnaoh3e7ulx unique (user_id, restaurant_type_id);
