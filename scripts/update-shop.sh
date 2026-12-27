#!/usr/bin/env bash
# يثبّت النظام على جهاز المحل أول مرة، ثم يحدّثه إلى آخر إصدار
#   bash scripts/update-shop.sh          آخر إصدار
#   bash scripts/update-shop.sh 1.0.0    إصدار محدد
# النسخة الاحتياطية قبل التحديث والرجوع عند الفشل في deploy-local.sh
set -euo pipefail

fail() { echo "✗ $1"; exit 1; }

# كله في دالة، لأن git يبدّل هذا الملف نفسه أثناء العمل
main() {
  cd "$(dirname "$0")/.."
  . scripts/settings.sh
  local releases=${RELEASES_URL:-https://github.com/A7madSwalhi/aljazeera-mobile-debts/releases/download}
  local version old_code old_image name

  docker info > /dev/null 2>&1 || fail "Docker لا يعمل. شغّله ثم أعد الأمر"
  [ -z "$(git status --porcelain --untracked-files=no)" ] || fail "ملفات النظام في هذا المجلد معدلة. اطلب مساعدة تقنية"
  git fetch --quiet --tags origin || fail "لا يوجد اتصال بالإنترنت. لم يتغير شيء"
  version=${1:-$(git tag -l 'v*' --sort=-v:refname | grep -E '^v[0-9]+\.[0-9]+\.[0-9]+$' | head -1)}
  version=${version#v}
  git rev-parse -q --verify "refs/tags/v$version" > /dev/null || fail "لا يوجد إصدار $version"
  git cat-file -e "v$version:scripts/update-shop.sh" 2> /dev/null \
    || fail "الإصدار $version أقدم من هذا الأمر، ولا يُثبّت به"

  first_settings
  old_code=$(git rev-parse HEAD)
  old_image=$(get APP_IMAGE)
  if [ -z "${1:-}" ] && [ "$old_code" = "$(git rev-parse "v$version^{commit}")" ] && [[ $old_image == *":$version" ]]; then
    echo "✓ النظام على آخر إصدار: $version"
    return
  fi

  name="aljazeera-mobile-debts-$version.tar.gz"
  downloads=$(mktemp -d)
  trap 'rm -rf "$downloads"' EXIT
  echo "تنزيل الإصدار $version"
  curl -fL --retry 3 --progress-bar -o "$downloads/$name" "$releases/v$version/$name" \
    && curl -fsSL --retry 3 -o "$downloads/$name.sha256" "$releases/v$version/$name.sha256" \
    || fail "لم يكتمل التنزيل. لم يتغير شيء"
  (cd "$downloads" && sha256sum -c "$name.sha256" > /dev/null 2>&1) || fail "الملف المنزّل تالف. لم يتغير شيء"

  git checkout --quiet "v$version"
  if bash scripts/deploy-local.sh "$downloads/$name"; then
    echo "✓ الإصدار الآن: $version"
    return
  fi
  git checkout --quiet "$old_code"
  # بملفات التشغيل السابقة أيضًا، وليس بالصورة السابقة وحدها
  if [ -n "$old_image" ] && [ "$(get APP_IMAGE)" = "$old_image" ]; then
    docker compose up -d --no-build --wait --wait-timeout 180 || true
  fi
  fail "لم ينجح التحديث إلى $version. الرسالة أعلاه تذكر حالة النظام"
}

# كلمة سر القاعدة عشوائية ولا يحتاجها أحد، لأن النسخة الاحتياطية لا تعتمد عليها
first_settings() {
  [ ! -f "$settings" ] || return 0
  if docker volume inspect "${COMPOSE_PROJECT_NAME:-aljazeera-debts}_db" > /dev/null 2>&1; then
    fail "ملف $settings غير موجود، مع أن قاعدة البيانات موجودة. لا تحذف شيئًا، واطلب مساعدة تقنية"
  fi
  (umask 077; printf 'DB_PASSWORD=%s\nAPP_PORT=%s\n' "$(openssl rand -hex 24)" "${APP_PORT:-8080}" > "$settings")
}

main "$@"
exit
