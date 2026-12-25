#!/usr/bin/env bash
# يبني قاعدة فارغة من الـ migrations ثم يفحص القيود
set -euo pipefail
dir=backend/src/main/resources/db/migration
[ -d "$dir" ] || dir=database/migrations
export PGDATABASE=${PGDATABASE:-postgres}
while IFS= read -r f; do
  echo "→ $(basename "$f")"
  psql -X -q -1 -v ON_ERROR_STOP=1 -f "$f"
done < <(find "$dir" -name 'V*__*.sql' | sort -V)
psql -X -q -v ON_ERROR_STOP=1 -f database/checks.sql
