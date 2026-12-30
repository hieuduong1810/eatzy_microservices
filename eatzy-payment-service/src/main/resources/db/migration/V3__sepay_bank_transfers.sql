-- Every incoming bank transfer reported by SePay, also those that belong to no order.
create table bank_transfers (
    id bigint not null auto_increment,
    -- Same for the webhook, its retries and the reconciliation API, whose IDs differ.
    fingerprint varchar(64) not null,
    provider_id varchar(64),
    reference_code varchar(100),
    account_number varchar(64) not null,
    amount decimal(15,2) not null,
    payment_code varchar(64),
    content TEXT,
    transferred_at datetime(6),
    received_at datetime(6) not null,
    order_id bigint,
    top_up_id bigint,
    status varchar(32) not null,
    note varchar(255),
    raw_json TEXT not null,
    resolved_at datetime(6),
    version bigint,
    primary key (id),
    constraint uk_bank_transfer_fingerprint unique (fingerprint),
    index ix_bank_transfer_status (status, id),
    index ix_bank_transfer_order (order_id),
    index ix_bank_transfer_top_up (top_up_id)
) engine=InnoDB;

-- Money that somebody wants to put into the own wallet by bank transfer.
create table wallet_top_ups (
    id bigint not null auto_increment,
    user_id bigint not null,
    code varchar(64) not null,
    amount decimal(15,2) not null,
    status varchar(32) not null,
    created_at datetime(6) not null,
    expires_at datetime(6) not null,
    paid_at datetime(6),
    version bigint,
    primary key (id),
    constraint uk_wallet_top_up_code unique (code),
    index ix_wallet_top_up_user (user_id, status, expires_at)
) engine=InnoDB;
