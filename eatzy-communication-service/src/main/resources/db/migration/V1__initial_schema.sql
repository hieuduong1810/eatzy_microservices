-- Initial schema for NEW databases only.
-- Existing installations must pass schema/data preflight before an explicit baseline.
-- Never edit an applied migration; add the next version instead.

create table chat_messages (is_read bit, id bigint not null auto_increment, order_id bigint not null, recipient_id bigint, sender_id bigint not null, sent_at datetime(6), message_content TEXT, message_type varchar(255), sender_type varchar(255), primary key (id)) engine=InnoDB;
