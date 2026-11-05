-- Initial schema for NEW databases only.
-- Existing installations must pass schema/data preflight before an explicit baseline.
-- Never edit an applied migration; add the next version instead.

create table system_configuration (id bigint not null auto_increment, last_updated_by bigint, updated_at datetime(6), config_key varchar(255), config_value TEXT, description TEXT, primary key (id)) engine=InnoDB;
alter table system_configuration add constraint UK9f5ig4gsn7vy76rxoxnduvo26 unique (config_key);
