#!/usr/bin/env bash
# يتأكد أن آخر commit على develop دخل من خلال PR، وليس push مباشر
set -euo pipefail
n=$(gh api "repos/$GITHUB_REPOSITORY/commits/$1/pulls" --jq '[.[] | select(.merged_at != null)] | length')
[ "$n" -gt 0 ] || { echo "::error::push مباشر على develop. كل تغيير يدخل من PR"; exit 1; }
echo "✓ دخل من خلال PR"
