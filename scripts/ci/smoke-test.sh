#!/usr/bin/env bash
# يشغّل الصورة مع قاعدة بيانات فارغة، ويتأكد أنها تعمل قبل رفعها.  <image> [--keep]
set -euo pipefail
cd "$(dirname "$0")/../.."
export APP_IMAGE=$1 APP_PORT=${APP_PORT:-18080} DB_PASSWORD=smoke-test COMPOSE_PROJECT_NAME=debts-smoke
url="http://127.0.0.1:$APP_PORT"
dc() { docker compose --env-file /dev/null -f compose.yaml "$@"; }
finish() { code=$?; [ "$code" = 0 ] || dc logs --tail 100 || true; [ "$code" = 0 ] && [ "${KEEP:-}" = 1 ] || dc down -v --remove-orphans >/dev/null 2>&1; exit "$code"; }
trap finish EXIT
[ "${2:-}" = --keep ] && KEEP=1

dc down -v --remove-orphans >/dev/null 2>&1 || true
dc up -d --no-build --wait --wait-timeout 180
grep -q '"UP"' <<< "$(curl -fsS "$url/actuator/health")"
grep -qi '<html' <<< "$(curl -fsS "$url/")"
code=$(curl -s -o /dev/null -w '%{http_code}' "$url/actuator/env")
[ "$code" != 200 ] || { echo "::error::actuator/env مفتوح"; exit 1; }
# إعادة التشغيل على قاعدة فيها بيانات: الـ migrations لا تتكرر ولا تفشل
dc restart app >/dev/null
dc up -d --no-build --wait --wait-timeout 180
echo "✓ الصورة تعمل"
