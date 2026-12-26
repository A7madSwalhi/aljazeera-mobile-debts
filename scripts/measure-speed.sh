#!/usr/bin/env bash
# يقيس سرعة قائمة المدينين (NFR-03) والتقارير مع 5,000 زبون و50,000 فاتورة مخترعة.
#   docker build -t aljazeera-mobile-debts:test . && bash scripts/measure-debtors.sh aljazeera-mobile-debts:test
#   مع --keep يبقى التطبيق مفتوحًا للتجربة، ويُطبع أمر حذفه.
# يشغّل نسخة خاصة به بقاعدة مؤقتة اسمها debts_throwaway. لا يأخذ عنوان قاعدة ولا يقرأ .env،
# فلا يصل إلى بيانات المحل. و database/big-data.sql يرفض وحده أي قاعدة أخرى.
set -euo pipefail
cd "$(dirname "$0")/.."
export APP_IMAGE=${1:?اكتب اسم الصورة} APP_BIND=127.0.0.1 APP_PORT=${APP_PORT:-18090}
export DB_PASSWORD=throwaway COMPOSE_PROJECT_NAME=debts-measure
url="http://127.0.0.1:$APP_PORT" user=owner password=Throwaway-2026-pass limit=2

override='
services:
  db:
    environment: { POSTGRES_DB: debts_throwaway }
    healthcheck: { test: ["CMD", "pg_isready", "-U", "debts", "-d", "debts_throwaway"] }
  app:
    environment: { SPRING_DATASOURCE_URL: "jdbc:postgresql://db:5432/debts_throwaway" }'
dc() { docker compose --progress quiet --env-file /dev/null -f compose.yaml -f - "$@" <<< "$override"; }
remove() { dc down -v --remove-orphans >/dev/null 2>&1; }
tmp=$(mktemp -d)
finish() { code=$?; rm -rf "$tmp"; [ "$code" = 0 ] && [ "${keep:-}" = 1 ] || remove; exit "$code"; }
trap finish EXIT
[ "${2:-}" = --keep ] && keep=1

remove || true
dc up -d --no-build --wait --wait-timeout 180

call() { curl -fsS -b "$tmp/jar" -c "$tmp/jar" "$@"; }
send() {
  token=$(call "$url/api/auth/csrf" | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')
  call -o /dev/null -H "X-CSRF-TOKEN: $token" -H 'Content-Type: application/json' -d "$2" "$url$1"
}
send /api/setup "{\"fullName\":\"صاحب المحل\",\"username\":\"$user\",\"password\":\"$password\"}"
send /api/auth/login "{\"username\":\"$user\",\"password\":\"$password\"}"

echo "إضافة البيانات..."
dc cp database/big-data.sql db:/tmp/big-data.sql >/dev/null 2>&1
dc exec -T db psql -q -v ON_ERROR_STOP=1 -U debts -d debts_throwaway -f /tmp/big-data.sql
dc exec -T db psql -At -U debts -d debts_throwaway -c \
  "SELECT 'زبائن ' || (SELECT count(*) FROM customers) || '، فواتير ' || (SELECT count(*) FROM invoice_balances) || '، دفعات ' || (SELECT count(*) FROM payments)"

slow=0
measure() {
  local worst=0 seconds
  for _ in 1 2 3 4 5; do
    seconds=$(call -o /dev/null -w '%{time_total}' "$url/api/$2")
    worst=$(awk -v a="$worst" -v b="$seconds" 'BEGIN { print (b > a) ? b : a }')
  done
  echo "$1: أبطأ 5 طلبات $worst ثانية"
  awk -v a="$worst" -v b="$limit" 'BEGIN { exit !(a > b) }' && slow=1 || true
}
measure "المدينون: الصفحة الأولى" "debtors"
measure "المدينون: المتأخرون فقط" "debtors?late=true"
measure "المدينون: بحث" "debtors?q=%D8%A7%D8%AD%D9%85%D8%AF"
measure "المدينون: صفحة بعيدة" "debtors?page=200"
measure "تقرير الزبائن" "reports/customers"
measure "تقرير الزبائن بكل الفلاتر" "reports/customers?period=YEAR&count=1&amount=50&basis=TOTAL&status=LATE"
measure "تقرير الفواتير" "reports/invoices"
measure "تقرير الفواتير بكل الفلاتر" "reports/invoices?period=YEAR&customerId=20&amount=1&status=OPEN"
measure "تقرير الفواتير: صفحة بعيدة" "reports/invoices?page=2400"
measure "تقرير التحصيل" "reports/collection"
measure "تقرير التحصيل بكل الفلاتر" "reports/collection?period=YEAR&customerId=20&amount=1&method=CASH"
measure "أعمار الديون" "reports/ageing"
measure "أعمار الديون بكل الفلاتر" "reports/ageing?customerId=20&amount=1"
measure "أعمار الديون: صفحة بعيدة" "reports/ageing?page=200"
measure "تفاصيل زبون" "reports/customer-details?customerId=20"
measure "تفاصيل زبون في فترة" "reports/customer-details?customerId=20&period=YEAR"

if [ "${keep:-}" = 1 ]; then
  echo "$url  المستخدم $user وكلمة السر $password"
  echo "الحذف: docker compose -p $COMPOSE_PROJECT_NAME down -v"
fi
[ "$slow" = 0 ] || { echo "أبطأ من $limit ثانية"; exit 1; }
echo "✓ أسرع من $limit ثانية"
