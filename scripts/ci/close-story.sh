#!/usr/bin/env bash
# يغلق الـ story بعد نجاح كل الـ pipeline على develop.  <sha>
set -euo pipefail
R=$GITHUB_REPOSITORY
pr=$(gh api "repos/$R/commits/$1/pulls" --jq '[.[] | select(.merged_at != null)][0] | select(. != null) | "\(.number) \(.head.ref)"')
if ! [[ $pr =~ ^([0-9]+)\ (feature|bugfix|enhancement|hotfix|chore|docs)/([0-9]+)- ]]; then
  echo "لا توجد story مرتبطة بهذا الدمج"; exit 0
fi
n=${BASH_REMATCH[1]} issue=${BASH_REMATCH[3]}
[ "$(gh issue view "$issue" --repo "$R" --json state --jq .state)" = OPEN ] || { echo "الـ story #$issue مغلقة سابقًا"; exit 0; }

run="$GITHUB_SERVER_URL/$R/actions/runs/$GITHUB_RUN_ID"
left=$(gh issue view "$issue" --repo "$R" --json body --jq .body | tr -d '\r' | grep -E '^[[:space:]]*- \[ \] .' || true)
if [ -n "$left" ]; then
  gh issue comment "$issue" --repo "$R" --body "كل الاختبارات نجحت، لكن الـ story بقيت مفتوحة لأن هذه البنود غير معلّمة:

$left

علّم ما تحقق منها، ثم أعد تشغيل job باسم Close story: $run"
  echo "::error::بنود غير مكتملة في #$issue"
  exit 1
fi

image=''
[ "${IMAGE_RESULT:-}" != success ] || image="
- الصورة: \`${DOCKERHUB_USERNAME:-}/aljazeera-mobile-debts:sha-${1:0:7}\`"
for l in "status: in-progress" "status: in-review" "status: blocked"; do
  gh issue edit "$issue" --repo "$R" --remove-label "$l" >/dev/null 2>&1 || true
done
gh issue close "$issue" --repo "$R" --reason completed --comment "اكتملت.

- الـ PR: #$n$image
- الفحص: $run"
echo "✓ أُغلقت #$issue"
