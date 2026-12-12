#!/usr/bin/env bash
set -euo pipefail
umask 077

: "${PUBLIC_CUSTOMER:?}"
: "${PUBLIC_DRIVER:?}"
: "${PUBLIC_RESTAURANT:?}"
: "${PUBLIC_ADMIN:?}"

cloud-init status --wait
docker compose version
install -d -m 700 /opt/eatzy/backend /opt/eatzy/frontend
docker network inspect eatzy-cloud >/dev/null 2>&1 || docker network create eatzy-cloud
for volume in eatzy-cloud-kafka-data eatzy-cloud-zookeeper-data eatzy-cloud-zookeeper-log; do
  docker volume create "$volume" > /dev/null
done

cd /opt/eatzy/backend
if ! test -s .env; then
  keystore_password=$(openssl rand -hex 24)
  {
    printf 'DB_HOST=mariadb\nDB_PORT=3306\nDB_USERNAME=eatzy\n'
    printf 'REDIS_HOST=redis\nREDIS_PORT=6379\n'
    for name in DB_PASSWORD MARIADB_ROOT_PASSWORD REDIS_PASSWORD EATZY_METRICS_TOKEN; do
      printf '%s=%s\n' "$name" "$(openssl rand -hex 32)"
    done
    for service in AUTH ORDER RESTAURANT CART PAYMENT COMMUNICATION INTERACTION; do
      printf 'INTERNAL_%s_TOKEN=%s\n' "$service" "$(openssl rand -hex 32)"
    done
    printf 'OTP_DELIVERY_KEY=%s\n' "$(openssl rand -base64 32)"
    printf 'JWT_KEYSTORE_FILE=./eatzy.jks\nJWT_KEYSTORE_PASSWORD=%s\n' "$keystore_password"
    printf 'JAVA_TOOL_OPTIONS=-Xms64m -Xmx384m\n'
    printf 'MANAGEMENT_HEALTH_MAIL_ENABLED=false\n'
    printf 'KAFKA_DATA_VOLUME=eatzy-cloud-kafka-data\nZOOKEEPER_DATA_VOLUME=eatzy-cloud-zookeeper-data\nZOOKEEPER_LOG_VOLUME=eatzy-cloud-zookeeper-log\n'
    printf 'APP_ALLOWED_ORIGINS=https://%s,https://%s,https://%s,https://%s\n' "$PUBLIC_CUSTOMER" "$PUBLIC_DRIVER" "$PUBLIC_RESTAURANT" "$PUBLIC_ADMIN"
    printf 'PAYMENT_TREASURY_USER_ID=16\n'
    printf 'EATZY_PAYMENT_VNPAY_REQUIRED=false\n'
    printf 'MAPBOX_ACCESS_TOKEN=\n'
    printf 'VNPAY_RETURN_URL=https://%s/payment/vnpay-return\n' "$PUBLIC_CUSTOMER"
  } > .env.new
  docker run --rm -v "$PWD:/keys" -e "KEYSTORE_PASSWORD=$keystore_password" eclipse-temurin:17-jre-alpine \
    keytool -genkeypair -alias eatzy -keyalg RSA -keysize 2048 -validity 3650 -storetype JKS \
    -keystore /keys/eatzy.jks.new -storepass:env KEYSTORE_PASSWORD -keypass:env KEYSTORE_PASSWORD \
    -dname 'CN=Eatzy Azure Demo'
  chmod 600 eatzy.jks.new
  mv eatzy.jks.new eatzy.jks
  mv .env.new .env
fi
if ! grep -q '^EATZY_PAYMENT_VNPAY_REQUIRED=' .env; then
  printf 'EATZY_PAYMENT_VNPAY_REQUIRED=false\n' >> .env
fi
if ! grep -q '^MAPBOX_ACCESS_TOKEN=' .env; then
  printf 'MAPBOX_ACCESS_TOKEN=\n' >> .env
fi

cat > /etc/caddy/Caddyfile.new <<CADDY
$PUBLIC_CUSTOMER {
  handle /ws* {
    reverse_proxy 127.0.0.1:8080
  }
  handle {
    reverse_proxy 127.0.0.1:3001
  }
}
$PUBLIC_ADMIN {
  reverse_proxy 127.0.0.1:3002
}
$PUBLIC_DRIVER {
  reverse_proxy 127.0.0.1:3003
}
$PUBLIC_RESTAURANT {
  reverse_proxy 127.0.0.1:3004
}
CADDY
caddy validate --config /etc/caddy/Caddyfile.new --adapter caddyfile
install -m 644 /etc/caddy/Caddyfile.new /etc/caddy/Caddyfile
rm -f /etc/caddy/Caddyfile.new
systemctl enable caddy
systemctl restart caddy
printf 'Eatzy VM bootstrap finished\n'
