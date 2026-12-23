-- Emails may be reused after account deletion. Never assign historical rows by email alone.
-- Unresolved V2 rows remain intact and invisible to user APIs until explicitly reconciled.
alter table notification_inbox add column recipient_user_id bigint null;
alter table notification_inbox drop index uk_notification_delivery;
alter table notification_inbox drop index ix_notification_owner_id;
alter table notification_inbox add constraint uk_notification_delivery_user unique (delivery_key, recipient_user_id);
create index ix_notification_user_id on notification_inbox (recipient_user_id, id);
