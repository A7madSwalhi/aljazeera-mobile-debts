#!/usr/bin/env bash
# يفحص الملفات المعدلة:  <base> <head> <PR title>
set -euo pipefail
base=$(git merge-base "$1" "$2"); head=$2; title=${3:-}
BAD=0
fail() { echo "::error::$1"; BAD=1; }
changed() { git diff --name-only --diff-filter="$1" "$base" "$head" -- "${@:2}"; }

while IFS= read -r f; do
  [ -n "$f" ] || continue
  case "/$f" in
    */.env|*/.env.local|*.pem|*.key|*.p12|*.jks|*.dump|*id_rsa*) fail "ملف حساس لا يُرفع: $f" ;;
  esac
  [ "$(git cat-file -s "$head:$f")" -le 5242880 ] || fail "ملف أكبر من 5 ميجابايت: $f"
done < <(git -c core.quotepath=off diff --name-only --diff-filter=AMR "$base" "$head")

added=$(git diff -U0 "$base" "$head" -- . ':!scripts/ci' | grep -E '^\+[^+]' || true)
if grep -Eq -- '-----BEGIN [A-Z ]*PRIVATE KEY|gh[pousr]_[A-Za-z0-9]{30,}|github_pat_[A-Za-z0-9_]{30,}' <<< "$added"; then
  fail "يوجد مفتاح أو token داخل التعديلات. ألغه فورًا ثم احذفه من الـ history"
fi
if grep -Eq '^\+(<<<<<<<|>>>>>>>) ' <<< "$added"; then fail "علامات merge conflict لم تُحل"; fi

M=backend/src/main/resources/db/migration
old=$(git diff --no-renames --name-only --diff-filter=MD "$base" "$head" -- "$M")
[ -z "$old" ] || fail "migration مدموجة سابقًا لا تُعدّل. أضف ملفًا جديدًا: $(echo $old)"
dup=$(git ls-tree --name-only "$head" "$M/" | sed -E 's#.*/(V[0-9.]+)__.*#\1#' | sort | uniq -d)
[ -z "$dup" ] || fail "رقم migration مكرر: $(echo $dup)"

tests=$(git diff -U0 "$base" "$head" -- backend/src/test frontend/src frontend/e2e | grep -E '^\+[^+]' || true)
if grep -Eq '@([A-Za-z0-9_]+\.)*Disabled|\b(it|test|describe)\.(skip|only)\(' <<< "$tests"; then fail "اختبار معطّل، أو only يخفي باقي الاختبارات"; fi

if [[ $title =~ ^(feat|fix|perf)[\(!:] ]]; then
  if [ -n "$(changed AM backend/src/main/java)" ] && [ -z "$(changed AM backend/src/test)" ]; then fail "كود backend جديد دون اختبار"; fi
  src=$(changed AM frontend/src | grep -E '\.tsx?$' | grep -Ev '\.(test|spec)\.tsx?$|\.d\.ts$' || true)
  if [ -n "$src" ] && [ -z "$(changed AM frontend | grep -E '\.(test|spec)\.tsx?$' || true)" ]; then fail "كود frontend جديد دون اختبار"; fi
fi
[ "$BAD" = 1 ] || echo "✓ التعديلات سليمة"
exit "$BAD"
