#!/usr/bin/env bash
# يفتح النظام لأجهزة شبكة المحل باتصال مشفر (HTTPS)
#   bash scripts/shop-network.sh 192.168.1.50   يفتحه على عنوان هذا الجهاز، أو يجدد الشهادة، أو يغيّر العنوان
#   bash scripts/shop-network.sh                يعرض العنوان وتاريخ انتهاء الشهادة
#   bash scripts/shop-network.sh off            يعيده إلى هذا الجهاز فقط
set -euo pipefail
# في Git Bash على Windows: لا تغيّر مسارات الحاوية إلى مسارات Windows
export MSYS_NO_PATHCONV=1
cd "$(dirname "$0")/.."
. scripts/settings.sh
file=aljazeera-ca.crt

fail() { echo "✗ $1"; exit 1; }
start() { docker compose up -d --no-build --wait --wait-timeout 180; }
close() { change 'COMPOSE_PATH_SEPARATOR|COMPOSE_FILE'; start; }
certificate() { docker compose exec -T -u root app network-certificate "$@"; }

[ -f "$settings" ] || fail "النظام غير مثبّت بعد"
case ${1:-} in
  '')
    [ -n "$(get COMPOSE_FILE)" ] && echo "النظام مفتوح لأجهزة الشبكة" || echo "النظام على هذا الجهاز فقط"
    certificate
    exit
    ;;
  off)
    close
    echo "✓ النظام على هذا الجهاز فقط"
    exit
    ;;
esac

# الشهادة قبل الإعداد، لأن النظام لا يبدأ على الشبكة دونها
certificate "$1" || fail "لم يتغير شيء. إذا كان النظام متوقفًا فشغّله: docker compose up -d --no-build"
docker compose exec -T app cat /data/https/ca.crt > "$file"
change 'COMPOSE_PATH_SEPARATOR|COMPOSE_FILE' 'COMPOSE_PATH_SEPARATOR=,' 'COMPOSE_FILE=compose.yaml,compose.lan.yaml'
if ! start; then
  docker compose logs --tail 30 app || true
  close || true
  fail "لم يُفتح النظام على الشبكة، وعاد إلى هذا الجهاز فقط"
fi

port=$(get LAN_PORT)
address="$1:${port:-8443}"
# الشهادة الجديدة تُستخدم خلال ثوانٍ دون إعادة تشغيل
for _ in $(seq 10); do
  if docker compose exec -T app sh -c "echo | timeout 3 openssl s_client -connect $address -CAfile /data/https/ca.crt \
      -verify_ip $1 -verify_return_error" > /dev/null 2>&1; then
    echo "✓ العنوان على كل جهاز في الشبكة: https://$address"
    echo "الملف الذي يُثبّت على كل موبايل: $file"
    exit 0
  fi
  sleep 2
done
echo "النظام يعمل، لكن لا يرد على https://$address"
fail "تأكد أن $1 هو عنوان هذا الجهاز على الشبكة"
