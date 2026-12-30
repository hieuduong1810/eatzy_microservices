-- What an administrator looks after: ALL for a main one, otherwise names of AdminArea with a comma between them.
-- Empty means nothing, so that an account that becomes an administrator by mistake sees nothing.
ALTER TABLE users ADD COLUMN admin_areas VARCHAR(255) NULL;
-- Those there are now keep all they can do
UPDATE users SET admin_areas = 'ALL' WHERE role_id IN (SELECT id FROM roles WHERE UPPER(name) IN ('ADMIN', 'ROLE_ADMIN'));
-- Reads and locks only the administrators, never the whole table
CREATE INDEX ix_users_admin_areas ON users (admin_areas);
