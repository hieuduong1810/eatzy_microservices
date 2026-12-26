#!/bin/sh
# Runs once, inside the NEW demo container only: schema, roles, permissions and system_configuration of main.
# eatzy-sim then replaces every person, order and payment with generated ones.
set -eu
export MYSQL_PWD="$MARIADB_ROOT_PASSWORD"
mariadb --default-character-set=utf8mb4 -uroot < /seed/eatzy-dev-seed.sql
mariadb -uroot <<SQL
CREATE DATABASE eatzy_ai_db CHARACTER SET utf8mb4;
CREATE DATABASE eatzy_demo_marker;
GRANT ALL PRIVILEGES ON \`eatzy\_%\`.* TO '$MARIADB_USER'@'%';
FLUSH PRIVILEGES;
SQL
