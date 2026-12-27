#!/usr/bin/env bash
# يقيس سرعة كل الصفحات والبحث والحفظ (NFR-03) مع 5,000 زبون و50,000 فاتورة مخترعة. يحتاج curl وjq.
#   docker build -t aljazeera-mobile-debts:test . && bash scripts/measure-speed.sh aljazeera-mobile-debts:test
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
csrf() { token=$(call "$url/api/auth/csrf" | jq -r .token); }
# باقي المعطيات خيارات لـ curl
post() { call -H "X-CSRF-TOKEN: $token" -H 'Content-Type: application/json' -d "$2" "${@:3}" "$url$1"; }
send() { csrf; post "$1" "$2" -o /dev/null; }
send /api/setup "{\"fullName\":\"صاحب المحل\",\"username\":\"$user\",\"password\":\"$password\"}"
send /api/auth/login "{\"username\":\"$user\",\"password\":\"$password\"}"

echo "إضافة البيانات..."
dc cp database/big-data.sql db:/tmp/big-data.sql >/dev/null 2>&1
dc exec -T db psql -q -v ON_ERROR_STOP=1 -U debts -d debts_throwaway -f /tmp/big-data.sql
dc exec -T db psql -At -U debts -d debts_throwaway -c \
  "SELECT 'زبائن ' || (SELECT count(*) FROM customers) || '، فواتير ' || (SELECT count(*) FROM invoice_balances) || '، دفعات ' || (SELECT count(*) FROM payments)"

slow=0
# الاسم، ثم أمر يطبع مدة طلب واحد بالثواني
worst() {
  local worst=0 seconds
  for _ in 1 2 3 4 5; do
    seconds=$("${@:2}")
    worst=$(awk -v a="$worst" -v b="$seconds" 'BEGIN { print (b > a) ? b : a }')
  done
  echo "$1: أبطأ 5 طلبات $worst ثانية"
  awk -v a="$worst" -v b="$limit" 'BEGIN { exit !(a > b) }' && slow=1 || true
}
get() { call -o /dev/null -w '%{time_total}' "$url/api/$1"; }
measure() { worst "$1" get "$2"; }
ahmad=%D8%A7%D8%AD%D9%85%D8%AF  # احمد
invoice=$(call "$url/api/invoices?page=1000" | jq '.items[0].id')

measure "المدينون: الصفحة الأولى" "debtors"
measure "المدينون: المتأخرون فقط" "debtors?late=true"
measure "المدينون: بحث" "debtors?q=$ahmad"
measure "المدينون: صفحة بعيدة" "debtors?page=200"
measure "الزبائن: الصفحة الأولى" "customers"
measure "الزبائن: بحث بالاسم" "customers?q=$ahmad"
measure "الزبائن: بحث بالهاتف" "customers?q=0790001"
measure "الزبائن: صفحة بعيدة" "customers?page=249"
measure "حساب زبون" "customers/20"
measure "الفواتير: الصفحة الأولى" "invoices"
measure "الفواتير: بحث بالاسم" "invoices?q=$ahmad"
measure "الفواتير: بحث بالرقم أو المبلغ" "invoices?q=90"
measure "الفواتير: بكل الفلاتر" "invoices?q=$ahmad&status=PARTIALLY_PAID&period=YEAR"
measure "الفواتير: صفحة بعيدة" "invoices?page=2500"
measure "صفحة فاتورة" "invoices/$invoice"
measure "المسودات" "invoices/drafts"
measure "فاتورة جديدة: بحث عن زبون" "invoices/customers?q=$ahmad"
measure "فاتورة جديدة: بحث عن سلعة" "invoices/products?q=samsung"
measure "دفعة جديدة: بحث عن زبون" "payments/customers?q=$ahmad"
measure "دفعة جديدة: الزبون وفواتيره" "payments/customers/20"
measure "السلع" "products"
measure "السلع: بحث" "products?q=samsung"
measure "التصنيفات" "categories"
measure "سجل العمليات: الصفحة الأولى" "audit-logs"
measure "سجل العمليات: بحث بالاسم" "audit-logs?q=$ahmad"
measure "سجل العمليات: بحث بالرقم" "audit-logs?q=51000"
measure "سجل العمليات: الإلغاء فقط" "audit-logs?action=VOID"
measure "سجل العمليات: صفحة بعيدة" "audit-logs?page=5000"
measure "المستخدمون" "users"
measure "الإعدادات" "settings"
measure "أسماء الشركات" "brand-names"
measure "النسخ الاحتياطية" "backups"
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

# الحفظ. كل طلب عملية جديدة بمفتاح جديد، ومبلغ الدفعة يختلف حتى لا تُسأل عن دفعة مشابهة
key() { cat /proc/sys/kernel/random/uuid; }
items=$(call "$url/api/products?size=2" | jq -c '[.items[] | {productId: .id, quantity: 1, unitPrice: .defaultPrice, listPrice: .defaultPrice}]')
save_invoice() {
  post /api/invoices "$(jq -nc --arg key "$(key)" --argjson items "$items" \
    '{requestKey: $key, customerId: 20, items: $items, firstPayment: {amount: "0.250", method: "CASH"}}')" \
    -o /dev/null -w '%{time_total}'
}
payment() {
  jq -nc --arg key "$(key)" --arg amount "1.$((RANDOM % 900 + 100))" \
    '{requestKey: $key, customerId: 20, amount: $amount, method: "CASH"}'
}
preview_payment() { post /api/payments/preview "$(payment)" -o /dev/null -w '%{time_total}'; }
save_payment() {
  local body seen
  body=$(payment)
  seen=$(post /api/payments/preview "$body")
  # ما يرسله زر الحفظ في صفحة الدفعة بعد المراجعة
  body=$(jq -c --argjson seen "$seen" '. + {
    reviewed: {paidAt: $seen.paidAt, balance: $seen.balanceBefore, similarReceiptNo: $seen.similarPayment.receiptNo,
      allocations: [$seen.allocations[] | {invoiceId, amount}]},
    confirmed: (if $seen.similarPayment then ["SIMILAR_PAYMENT"] else [] end)}' <<< "$body")
  post /api/payments "$body" -o /dev/null -w '%{time_total}'
}
csrf
worst "حفظ فاتورة مع دفعة أولى" save_invoice
worst "مراجعة دفعة" preview_payment
worst "حفظ دفعة" save_payment

if [ "${keep:-}" = 1 ]; then
  echo "$url  المستخدم $user وكلمة السر $password"
  echo "الحذف: docker compose -p $COMPOSE_PROJECT_NAME down -v"
fi
[ "$slow" = 0 ] || { echo "أبطأ من $limit ثانية"; exit 1; }
echo "✓ أسرع من $limit ثانية"
