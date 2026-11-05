-- Initial schema for NEW databases only.
-- Existing installations must pass schema/data preflight before an explicit baseline.
-- Never edit an applied migration; add the next version instead.

create table dish_categories (display_order integer, id bigint not null auto_increment, restaurant_id bigint, name varchar(255), slug varchar(255), primary key (id)) engine=InnoDB;
create table dishes (availability_quantity integer not null, price decimal(10,2), category_id bigint, id bigint not null auto_increment, restaurant_id bigint, version bigint, description TEXT, image_url varchar(255), name varchar(255), primary key (id)) engine=InnoDB;
create table event_outbox (attempts integer not null, published bit not null, id bigint not null auto_increment, next_attempt_at datetime(6), published_at datetime(6), topic varchar(80) not null, message_key varchar(120), payload_type varchar(180) not null, payload LONGTEXT not null, primary key (id)) engine=InnoDB;
create table menu_option_groups (max_choices integer, min_choices integer, dish_id bigint, id bigint not null auto_increment, group_name varchar(255), primary key (id)) engine=InnoDB;
create table menu_options (is_available bit, price_adjustment decimal(10,2), group_id bigint, id bigint not null auto_increment, name varchar(255), primary key (id)) engine=InnoDB;
create table restaurant_restaurant_type (restaurant_id bigint not null, restaurant_type_id bigint not null) engine=InnoDB;
create table restaurant_types (display_order integer not null, id bigint not null auto_increment, image varchar(255), name varchar(255), slug varchar(255), primary key (id)) engine=InnoDB;
create table restaurants (average_rating decimal(3,2), commission_rate decimal(5,2), five_star_count integer, four_star_count integer, latitude decimal(10,8), longitude decimal(11,8), one_star_count integer, three_star_count integer, two_star_count integer, id bigint not null auto_increment, owner_id bigint, address TEXT, avatar_url varchar(255), contact_phone varchar(255), cover_image_url varchar(255), description varchar(255), name varchar(255), schedule TEXT, slug varchar(255), status varchar(255), primary key (id)) engine=InnoDB;
create table stock_reservation_items (quantity integer not null, dish_id bigint not null, order_id bigint not null, primary key (dish_id, order_id)) engine=InnoDB;
create table stock_reservations (created_at datetime(6), order_id bigint not null, restaurant_id bigint, version bigint, state varchar(20) not null, fingerprint varchar(64), primary key (order_id)) engine=InnoDB;
alter table dish_categories add constraint UKqcru35w5g50pxo504clxlt02n unique (slug);
create index idx_event_outbox_due on event_outbox (published, next_attempt_at);
create index idx_restaurant_status_location on restaurants (status, latitude, longitude);
alter table restaurants add constraint UKbqfy5owwx6allqo3q7sfjk1il unique (slug);
alter table dish_categories add constraint FKc1ffjt836qf06m7w9k13thbmo foreign key (restaurant_id) references restaurants (id);
alter table dishes add constraint FKhjecv877f7mugty2rqdb97xox foreign key (category_id) references dish_categories (id);
alter table dishes add constraint FKpslsa9mci7gsfhwukb3mx7s6n foreign key (restaurant_id) references restaurants (id);
alter table menu_option_groups add constraint FK8bberw8cqk3bu8w11jrs3cxpl foreign key (dish_id) references dishes (id);
alter table menu_options add constraint FK8ton7oyd8sewcpsx5vo3lt8xe foreign key (group_id) references menu_option_groups (id);
alter table restaurant_restaurant_type add constraint FKk8nnaexf7lk4in1b1mh0h8m1s foreign key (restaurant_type_id) references restaurant_types (id);
alter table restaurant_restaurant_type add constraint FK55pw9pp0nij9ntfjuscapj3wx foreign key (restaurant_id) references restaurants (id);
alter table stock_reservation_items add constraint FK679erf3wtvq7w2vl3iro2p38c foreign key (order_id) references stock_reservations (order_id);
