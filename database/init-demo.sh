#!/bin/sh
set -eu
# Only the demo DB container mounts this initializer. Never connects to the host DB.
# Fresh demo uses curated history. Load fixtures omit this mount and retain the empty baseline.
if [ -f /seed/eatzy-demo-seed.sql ]; then
    MYSQL_PWD="$MARIADB_ROOT_PASSWORD" mariadb --batch --default-character-set=utf8mb4 -uroot < /seed/eatzy-demo-seed.sql
    marker=$(MYSQL_PWD="$MARIADB_ROOT_PASSWORD" mariadb -uroot -N -e "SELECT config_value FROM eatzy_system_config_db.system_configuration WHERE config_key='DEMO_HISTORY_VERSION'")
    [ "$marker" = "20261128-v1" ] || { echo "Unexpected demo history version" >&2; exit 1; }
    exit 0
fi
MYSQL_PWD="$MARIADB_ROOT_PASSWORD" mariadb --batch --default-character-set=utf8mb4 -uroot < /seed/eatzy-dev-seed.sql
{
    printf '%s\n' "SET @eatzy_demo_bootstrap = 'eatzy-demo-v1';"
    cat /seed/demo-baseline.sql
} | MYSQL_PWD="$MARIADB_ROOT_PASSWORD" mariadb --batch --default-character-set=utf8mb4 -uroot
