-- Existing sessions intentionally require a new login; no legacy token is promoted to a valid session.
alter table users add column session_id varchar(36);
