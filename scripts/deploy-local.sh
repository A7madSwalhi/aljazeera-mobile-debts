#!/usr/bin/env bash
# نشر على هذا الجهاز بـ Docker
#   bash scripts/deploy-local.sh build      يبني من الكود الموجود
#   bash scripts/deploy-local.sh develop    آخر نسخة من develop
#   bash scripts/deploy-local.sh 1.0.0      إصدار محدد
set -euo pipefail
cd "$(dirname "$0")/.."
tag=${1:?اكتب: build أو develop أو رقم إصدار}

[ -f .env ] || { echo "انسخ .env.example إلى .env واكتب DB_PASSWORD"; exit 1; }
get() { tr -d '\r' < .env | sed -n "s/^$1=//p" | tail -1; }
set_image() { { tr -d '\r' < .env | grep -v '^APP_IMAGE=' || true; echo "APP_IMAGE=$1"; } > .env.new && mv .env.new .env; }
[ -n "$(get DB_PASSWORD)" ] || { echo "DB_PASSWORD فارغة في .env"; exit 1; }
unset APP_IMAGE DB_PASSWORD

old=$(get APP_IMAGE)
if [ "$tag" = build ]; then
  new="aljazeera-mobile-debts:build-$(date +%Y%m%d-%H%M%S)"
  APP_IMAGE=$new docker compose build app
else
  user=$(get DOCKERHUB_USERNAME)
  [ -n "$user" ] || { echo "اكتب DOCKERHUB_USERNAME في .env"; exit 1; }
  new="$user/aljazeera-mobile-debts:$tag"
  docker pull "$new"
  # develop يتغير، فنحفظ الصورة برقمها حتى يعود النظام إليها إذا فشل تحديث لاحق
  new=$(docker image inspect --format '{{index .RepoDigests 0}}' "$new")
fi

if [ -n "$(docker compose ps -q --status running db)" ]; then
  mkdir -p backups
  dump="backups/before-$(date +%Y%m%d-%H%M%S).dump"
  docker compose exec -T db pg_dump -U debts -Fc debts > "$dump"
  [ -s "$dump" ] || { echo "فشلت النسخة الاحتياطية. لم يتغير شيء"; exit 1; }
  echo "نسخة احتياطية: $dump"
fi

set_image "$new"
if docker compose up -d --no-build --wait --wait-timeout 180; then
  echo "✓ يعمل على http://localhost:$(get APP_PORT | grep . || echo 8080)"
  exit 0
fi

echo "✗ فشل التشغيل. آخر السجلات:"
docker compose logs --tail 60 app || true
if [ -n "${dump:-}" ] && [ -n "$old" ]; then
  echo "رجوع إلى $old"
  set_image "$old"
  docker compose up -d --no-build --wait --wait-timeout 180 && echo "رجعت النسخة السابقة"
  echo "إذا لم تعمل، استعد $dump حسب docs/07-deployment/README.md"
fi
exit 1
