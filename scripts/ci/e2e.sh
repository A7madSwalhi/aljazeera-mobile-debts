#!/usr/bin/env bash
# مسارات كاملة بـ Playwright على الصورة نفسها.  <image>
set -euo pipefail
cd "$(dirname "$0")/../.."
export APP_PORT=18080
trap 'COMPOSE_PROJECT_NAME=debts-smoke DB_PASSWORD=x docker compose --env-file /dev/null -f compose.yaml down -v >/dev/null 2>&1' EXIT
bash scripts/ci/smoke-test.sh "$1" --keep
cd frontend
npm ci
npx playwright install --with-deps chromium
BASE_URL="http://127.0.0.1:$APP_PORT" npm run e2e
