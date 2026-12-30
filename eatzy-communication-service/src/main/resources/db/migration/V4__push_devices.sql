-- Phones that want to hear of news while the app is closed, and the pushes still to be sent to them.
create table push_devices (
    id bigint not null auto_increment,
    user_id bigint not null,
    app varchar(20) not null,
    platform varchar(20) not null,
    token varchar(512) not null,
    token_hash char(64) not null,
    created_at datetime(6) not null,
    last_seen_at datetime(6) not null,
    primary key (id),
    constraint uk_push_device_token unique (token_hash),
    index ix_push_device_user (user_id, app),
    index ix_push_device_seen (last_seen_at)
) engine=InnoDB;
create table push_messages (
    id bigint not null auto_increment,
    delivery_key varchar(200) not null,
    device_id bigint not null,
    news_id varchar(64) not null,
    title varchar(200) not null,
    body varchar(500) not null,
    url varchar(255) not null,
    created_at datetime(6) not null,
    expires_at datetime(6) not null,
    next_attempt_at datetime(6) not null,
    sent_at datetime(6),
    attempts integer not null,
    primary key (id),
    constraint uk_push_message unique (delivery_key, device_id),
    index ix_push_message_due (sent_at, next_attempt_at),
    index ix_push_message_expiry (expires_at),
    constraint fk_push_message_device foreign key (device_id) references push_devices (id) on delete cascade
) engine=InnoDB;
