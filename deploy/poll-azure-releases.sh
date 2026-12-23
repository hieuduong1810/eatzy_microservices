#!/usr/bin/env bash
set -euo pipefail
umask 077

kind=${1:?Use backend or frontend}
case "$kind" in
  backend) repo=hieuduong1810/eatzy_microservices ;;
  frontend) repo=eatzyAdmin/eatzy_frontend ;;
  *) exit 2 ;;
esac

cd "/opt/eatzy/$kind"
export DOCKERHUB_USER
DOCKERHUB_USER=$(cat .registry-namespace)
[[ "$DOCKERHUB_USER" =~ ^[a-z0-9][a-z0-9_-]+$ ]]
export EATZY_RELEASE_TAG
EATZY_RELEASE_TAG=$(curl -fsSL --proto '=https' --max-time 20 \
  "https://github.com/$repo/releases/download/azure-demo/$kind-release.json" |
  python3 -c 'import json,sys; print(json.load(sys.stdin)["releaseTag"])')
[[ "$EATZY_RELEASE_TAG" =~ ^main-[0-9a-f]{40}-[0-9]+-[0-9]+$ ]]

if [[ -f .eatzy-release ]] && [[ $(cat .eatzy-release) == "$EATZY_RELEASE_TAG" ]]; then
  exit 0
fi
if [[ "$kind" == backend ]]; then
  compose=(docker compose -p eatzy-backend -f docker-compose.prod.yml -f compose.azure.yml)
else
  compose=(docker compose -p eatzy-frontend -f compose.azure.yml)
fi

"${compose[@]}" config --quiet
"${compose[@]}" pull
if [[ "$kind" == backend ]]; then
  "${compose[@]}" up -d --no-build --wait --wait-timeout 180 mariadb redis
fi
"${compose[@]}" up -d --no-build --wait --wait-timeout 480
if [[ "$kind" == backend ]]; then
  python3 release-smoke.py
else
  for port in 3001 3002 3003 3004; do
    curl -fsSL --retry 3 --retry-all-errors --max-time 15 "http://127.0.0.1:$port/" -o /dev/null
  done
  curl -fsS --max-time 15 http://127.0.0.1:3004/sw.js -o /dev/null
fi
if [[ -s .eatzy-release ]]; then cp .eatzy-release .eatzy-previous-release; fi
printf '%s\n' "$EATZY_RELEASE_TAG" > .eatzy-release
