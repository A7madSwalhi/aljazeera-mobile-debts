#!/usr/bin/env bash
# يحدد رقم الإصدار من الفرع المدموج في master، ويتأكد أن فحوصه نجحت.  <sha>
#   release/1.2.0 → 1.2.0        hotfix/81-... → آخر إصدار + 0.0.1
# بلا PR إصدار (مثل أول رفع للمشروع): لا إصدار ولا خطأ
set -euo pipefail
R=$GITHUB_REPOSITORY
say() { echo "$1" >&2; }
die() { echo "::error::$1" >&2; exit 1; }

pr=$(gh api "repos/$R/commits/$1/pulls" --jq '[.[] | select(.merged_at != null and .base.ref == "master")][0] | select(. != null) | "\(.number) \(.head.ref)"')
last=$(git tag --list 'v[0-9]*.[0-9]*.[0-9]*' | sed 's/^v//' | sort -V | tail -1)
hotfix=false
if [[ $pr =~ ^([0-9]+)\ release/([0-9]+\.[0-9]+\.[0-9]+)$ ]]; then
  version=${BASH_REMATCH[2]}
elif [[ $pr =~ ^([0-9]+)\ hotfix/ ]]; then
  [ -n "$last" ] || die "لا يوجد إصدار سابق حتى يكون له hotfix"
  version="${last%.*}.$((${last##*.} + 1))"; hotfix=true
else
  say "ليس دمج إصدار. لا يوجد tag"; exit 0
fi
n=$(printf '%s' "$pr" | cut -d' ' -f1)

if [ -n "$last" ] && [ "$(printf '%s\n%s\n' "$last" "$version" | sort -V | tail -1)" != "$version" ] || [ "$last" = "$version" ]; then
  die "الإصدار $version ليس أحدث من v$last"
fi
bad=$(gh pr view "$n" --repo "$R" --json statusCheckRollup --jq '
  [.statusCheckRollup[] | select(.__typename == "CheckRun")]
  | group_by(.workflowName + .name) | map(max_by(.startedAt))
  | map(select((.conclusion == "SUCCESS" or .conclusion == "SKIPPED" or .conclusion == "NEUTRAL") | not) | .name) | join(", ")')
[ -z "$bad" ] || die "الـ PR #$n دُمج وفحوصه غير ناجحة: $bad. لن يأخذ tag"
say "✓ الإصدار v$version من #$n"
echo "version=$version"; echo "hotfix=$hotfix"
