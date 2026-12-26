#!/usr/bin/env bash
# Eatzy demo on its own database. The database in .env is never read or written.
#   demo.sh build           build the backend images from the current code
#   demo.sh up              start the stack on the demo database (creates it the first time)
#   demo.sh generate live   rebuild all demo data up to yesterday; the Advisor uses the real date
#   demo.sh generate report rebuild the data of the written report (01/09 to 08/12/2026); the Advisor's "today" is 09/12/2026
#   demo.sh check           only check the money and order rules
#   demo.sh real            put the stack back on the database in .env
set -euo pipefail
cd "$(dirname "$0")/../.."
FILES=(-f docker-compose.yml)
for f in local/compose.advisor.yml local/compose.arm64.yml; do [ -f "$f" ] && FILES+=(-f "$f"); done
DEMO=("${FILES[@]}" -f tools/eatzy-sim/demo-db/compose.yml)
APPS=(eatzy-auth-service eatzy-restaurant-service eatzy-order-service eatzy-cart-service eatzy-payment-service eatzy-communication-service
      eatzy-interaction-service eatzy-system-config-service eatzy-ai-service)
MODE_FILE=local/demo-today   # git-ignored; remembers the date the Advisor treats as today
dc() { docker compose --project-directory . "$@"; }
up() {
  ADVISOR_TODAY="$(cat "$MODE_FILE" 2>/dev/null || true)" dc "${DEMO[@]}" up -d --wait --wait-timeout 600
}
sim() {  # the password is read inside the demo container's network, never printed
  docker run --rm --network container:eatzy-demo-db -v "$PWD/tools/eatzy-sim:/app:ro" -v eatzy-sim-cache:/cache -v eatzy-sim-pip:/root/.cache/pip \
    -w /app --env-file <(sed -n 's/^DB_USERNAME=/DB_USER=/p; /^DB_PASSWORD=/p' .env) -e PYTHONDONTWRITEBYTECODE=1 -e DB_HOST=127.0.0.1 -e DB_PORT=3306 \
    python:3.12-slim sh -c 'pip install -q --root-user-action=ignore --disable-pip-version-check -r requirements.txt && exec python -m eatzy_sim.cli "$@"' sim "$@"
}
case "${1:-}" in
  build)
    sh gradlew prepareDockerArtifacts --parallel
    dc "${DEMO[@]}" build ;;
  up) up ;;
  generate)
    case "${2:-}" in
      live) RANGE=(); TODAY= ;;
      report) RANGE=(--from 2026-09-01 --to 2026-12-08); TODAY=2026-12-09 ;;
      *) echo "Use: demo.sh generate live | report"; exit 1 ;;
    esac
    dc "${DEMO[@]}" stop "${APPS[@]}"          # nothing may read or write half-built data
    sim backfill ${RANGE[@]+"${RANGE[@]}"}
    sim check
    mkdir -p "$(dirname "$MODE_FILE")" && printf '%s' "$TODAY" > "$MODE_FILE"
    dc "${DEMO[@]}" exec -T redis sh -c 'REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli flushall' >/dev/null   # demo volume only
    up ;;
  check) sim check ;;
  real) dc "${FILES[@]}" up -d --wait --wait-timeout 600 ;;
  *) sed -n '2,8p' "$0"; exit 1 ;;
esac
