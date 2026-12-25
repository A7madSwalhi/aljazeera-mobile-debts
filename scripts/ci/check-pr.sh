#!/usr/bin/env bash
# يفحص عنوان الـ PR وفرعه والـ story المرتبطة به
# المتغيرات: PR_TITLE, PR_BODY, PR_BRANCH, PR_BASE
set -euo pipefail
cd "$(dirname "$0")/../.."
BAD=0
fail() { echo "::error::$1"; BAD=1; }

if [ "$PR_BASE" = master ]; then
  [[ $PR_BRANCH =~ ^release/[0-9]+\.[0-9]+\.[0-9]+$ || $PR_BRANCH =~ ^hotfix/[0-9]+-[a-z0-9-]+$ ]] ||
    fail "إلى master يُقبل فقط release/x.y.z أو hotfix/<issue>-<name>"
fi
# فروع الإصدار وإرجاعها إلى develop بلا story
if [[ $PR_BRANCH =~ ^release/ || $PR_BRANCH = master ]]; then exit "$BAD"; fi

if ! [[ $PR_BRANCH =~ ^(feature|bugfix|enhancement|hotfix|chore|docs)/([0-9]+)-[a-z0-9-]+$ ]]; then
  fail "اسم الفرع يجب أن يكون مثل feature/26-payment-allocation"
  exit 1
fi
kind=${BASH_REMATCH[1]} issue=${BASH_REMATCH[2]}

tmp=$(mktemp); trap 'rm -f "$tmp"' EXIT
printf '%s\n' "$PR_TITLE" > "$tmp"
bash scripts/ci/check-commits.sh message "$tmp" || fail "عنوان الـ PR غير صحيح، وهو يصبح رسالة الـ squash"
[[ $PR_TITLE == *"(#$issue)" ]] || fail "رقم الـ issue في العنوان يجب أن يكون #$issue كما في اسم الفرع"

case $kind in
  feature)        ok='feat' ;;
  bugfix|hotfix)  ok='fix' ;;
  enhancement)    ok='feat|perf|refactor' ;;
  chore)          ok='chore|ci|build|test|refactor' ;;
  docs)           ok='docs' ;;
esac
[[ $PR_TITLE =~ ^($ok)[\(!:] ]] || fail "فرع $kind يحتاج عنوانًا من نوع: ${ok//|/, }"

if grep -Eiq '(close[sd]?|fix(e[sd])?|resolve[sd]?):?[[:space:]]+#[0-9]+' <<< "$PR_BODY"; then
  fail "لا تستخدم Closes أو Fixes. اكتب Story: #$issue، والـ pipeline يغلقها بعد نجاح كل شيء"
fi

state=$(gh issue view "$issue" --repo "$GITHUB_REPOSITORY" --json state --jq .state 2>/dev/null || echo NONE)
[ "$state" = OPEN ] || fail "الـ issue رقم $issue غير موجودة أو مغلقة"
[ "$BAD" = 1 ] || echo "✓ العنوان والفرع والـ story"
exit "$BAD"
