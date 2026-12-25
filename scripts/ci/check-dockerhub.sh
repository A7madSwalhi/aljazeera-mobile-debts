#!/usr/bin/env bash
# يسجل الدخول إلى Docker Hub، ويتأكد أن الـ repository موجود قبل الرفع، وخاص إذا كان مستودع GitHub خاصًا
# docker push ينشئ repository جديدًا إذا لم يكن موجودًا، وقد يكون عامًا
set -euo pipefail
name=aljazeera-mobile-debts
api=https://hub.docker.com/v2
[ -n "${DOCKERHUB_USERNAME:-}" ] || { echo "::error::أضف variable باسم DOCKERHUB_USERNAME في إعدادات GitHub"; exit 1; }
[ -n "${DOCKERHUB_TOKEN:-}" ] || { echo "::error::أضف secret باسم DOCKERHUB_TOKEN في إعدادات GitHub"; exit 1; }

jwt=$(jq -n '{identifier: env.DOCKERHUB_USERNAME, secret: env.DOCKERHUB_TOKEN}' |
  curl -fsS "$api/auth/token" -H 'Content-Type: application/json' -d @- | jq -r '.access_token // empty') || true
[ -n "$jwt" ] || { echo "::error::Docker Hub رفض الدخول. تأكد من الاسم والـ token"; exit 1; }
echo "::add-mask::$jwt"

private=$(curl -fsS "$api/namespaces/$DOCKERHUB_USERNAME/repositories/$name" -H "Authorization: Bearer $jwt" | jq -r '.is_private') || private=missing
case "$private" in
  true) ;;
  false) [ "${REPO_VISIBILITY:-}" = public ] ||
    { echo "::error::$DOCKERHUB_USERNAME/$name عام، والصورة تحتوي كود التطبيق. اجعله Private ثم أعد المحاولة"; exit 1; } ;;
  *) echo "::error::أنشئ repository باسم $name على Docker Hub أولًا"; exit 1 ;;
esac

printf '%s' "$DOCKERHUB_TOKEN" | docker login -u "$DOCKERHUB_USERNAME" --password-stdin
