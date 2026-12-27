#!/usr/bin/env bash
# نشر على هذا الجهاز بـ Docker
#   bash scripts/deploy-local.sh build      يبني من الكود الموجود
#   bash scripts/deploy-local.sh develop    آخر نسخة من develop
#   bash scripts/deploy-local.sh 1.0.0      إصدار محدد
#   bash scripts/deploy-local.sh <ملف.tar.gz>   ملف إصدار، دون إنترنت
set -euo pipefail
tag=${1:?اكتب: build أو develop أو رقم إصدار أو ملف إصدار}
case $tag in *.tar.gz) tag="$(cd "$(dirname "$tag")" && pwd)/$(basename "$tag")" ;; esac
cd "$(dirname "$0")/.."
. scripts/settings.sh

[ -f "$settings" ] || { echo "انسخ .env.example إلى .env واكتب DB_PASSWORD"; exit 1; }
[ -n "$(get DB_PASSWORD)" ] || { echo "DB_PASSWORD فارغة في .env"; exit 1; }
unset APP_IMAGE DB_PASSWORD

start() { docker compose up -d --no-build --wait --wait-timeout 180; }
sql() { docker compose exec -T db psql -U debts -v ON_ERROR_STOP=1 -tAq "$@"; }

old=$(get APP_IMAGE)
case $tag in
  build)
    new="aljazeera-mobile-debts:build-$(date +%Y%m%d-%H%M%S)"
    APP_IMAGE=$new docker compose build app
    ;;
  *.tar.gz)
    new=$(docker load < "$tag" | sed -n 's/^Loaded image: //p' | tail -1)
    [ -n "$new" ] || { echo "لا توجد صورة في الملف $tag"; exit 1; }
    ;;
  *)
    user=$(get DOCKERHUB_USERNAME)
    [ -n "$user" ] || { echo "اكتب DOCKERHUB_USERNAME في .env"; exit 1; }
    new="$user/aljazeera-mobile-debts:$tag"
    docker pull "$new"
    # develop يتغير، فنحفظ الصورة برقمها حتى يعود النظام إليها إذا فشل تحديث لاحق
    new=$(docker image inspect --format '{{index .RepoDigests 0}}' "$new")
    ;;
esac

# قاعدة البيانات أولًا، حتى تؤخذ النسخة أيضًا إذا كان النظام متوقفًا
APP_IMAGE=$new docker compose up -d --no-build --wait --wait-timeout 180 db \
  || { echo "قاعدة البيانات لا تعمل. لم يتغير شيء"; exit 1; }
used=$(sql -d debts -c "SELECT to_regclass('flyway_schema_history') IS NOT NULL")
if [ "$used" = t ]; then
  # يتوقف النظام قبل النسخة، فلا يُسجل بعدها شيء يضيع إذا رجعنا إليها
  stopped=$(docker compose ps -q --status running app)
  trap '[ -z "$stopped" ] || docker compose start app' EXIT
  docker compose stop app
  mkdir -p backups
  dump="backups/before-$(date +%Y%m%d-%H%M%S).dump"
  (umask 077; docker compose exec -T db pg_dump -U debts -Fc debts > "$dump") && [ -s "$dump" ] \
    || { echo "فشلت النسخة الاحتياطية. لم يتغير شيء"; exit 1; }
  echo "نسخة احتياطية: $dump"
  stopped=
fi

change APP_IMAGE "APP_IMAGE=$new"
if start; then
  port=$(get APP_PORT)
  echo "✓ يعمل على http://localhost:${port:-8080}"
  exit 0
fi

echo "✗ فشل التشغيل. آخر السجلات:"
docker compose logs --tail 60 app || true
[ -n "${dump:-}" ] && [ -n "$old" ] || exit 1

echo "رجوع إلى $old"
change APP_IMAGE "APP_IMAGE=$old"
if start; then
  echo "رجعت النسخة السابقة ببياناتها. لم يضع شيء"
  exit 1
fi

# النسخة السابقة لا تعمل على القاعدة بعد تغييرها. قاعدة الآن تبقى باسم آخر ولا تُحذف
echo "النسخة السابقة لا تعمل مع القاعدة الحالية. ترجع القاعدة إلى $dump"
kept="debts_failed_$(date +%Y%m%d%H%M%S)"
docker compose stop app
sql -d postgres -c "ALTER DATABASE debts RENAME TO $kept" -c "CREATE DATABASE debts"
if docker compose exec -T db pg_restore -U debts -d debts --exit-on-error < "$dump" && start; then
  echo "رجعت النسخة السابقة ببياناتها قبل التحديث. قاعدة التحديث الفاشل محفوظة باسم $kept"
else
  echo "لم ترجع النسخة السابقة وحدها. لا تحذف شيئًا، واطلب مساعدة تقنية"
  echo "البيانات قبل التحديث في $dump، وقاعدة التحديث الفاشل باسم $kept"
fi
exit 1
