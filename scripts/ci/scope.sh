#!/usr/bin/env bash
# يحدد أي jobs تعمل. تعديل الوثائق وحدها لا يشغّل الاختبارات
set -euo pipefail
has() { [ -e "$1" ] && echo true || echo false; }
code=true
if git cat-file -e "${1:-none}^{commit}" 2>/dev/null; then
  files=$(git -c core.quotepath=off diff --name-only "$(git merge-base "$1" "$2")" "$2")
  grep -Evq '^(docs|stories|design|\.claude|\.github/ISSUE_TEMPLATE)/|\.md$|^$' <<< "$files" || code=false
fi
b=$(has backend/pom.xml); f=$(has frontend/package.json)
app=false; [ "$b$f$(has Dockerfile)" = truetruetrue ] && app=true
echo "code=$code"; echo "backend=$b"; echo "frontend=$f"; echo "app=$app"; echo "e2e=$(has frontend/playwright.config.ts)"
