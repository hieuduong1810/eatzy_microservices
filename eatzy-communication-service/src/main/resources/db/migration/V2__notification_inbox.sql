create table notification_inbox (
    id bigint not null auto_increment,
    delivery_key varchar(200) not null,
    recipient_email varchar(255) not null,
    payload MEDIUMTEXT not null,
    created_at datetime(6) not null,
    read_at datetime(6),
    primary key (id),
    constraint uk_notification_delivery unique (delivery_key, recipient_email),
    index ix_notification_owner_id (recipient_email, id),
    index ix_notification_expiry (created_at, id)
) engine=InnoDB;
