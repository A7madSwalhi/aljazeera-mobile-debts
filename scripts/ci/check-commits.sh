#!/usr/bin/env bash
# يفحص رسائل الـ commits.  message <file>  |  range <base> <head>
# الصيغة: type(scope): subject (#issue)
set -euo pipefail

TYPES='feat|fix|perf|refactor|test|docs|chore|ci|build|revert'
SCOPES='auth|users|customers|products|invoices|payments|reports|audit|settings|backup|ui|db|api|ci|deps|docker|docs'
BAD=0
fail() { echo "✗ $1"; echo "  $2"; BAD=1; }

check() { # subject, second line
  local s=$1 second=$2 t
  # GitHub يضيف رقم الـ PR بعد رقم الـ issue عند squash
  t=$(printf '%s' "$s" | sed -E 's/( \(#[0-9]+\))+$//')
  if ! [[ $s =~ ^($TYPES)(\(($SCOPES)\))?!?:\ .+\ \(#[0-9]+\)$ ]]; then
    fail "$s" "المطلوب: type(scope): subject (#issue)   مثال: feat(payments): allocate payment to oldest invoices (#26)"
    if [[ $s =~ ^($TYPES)\(([^\)]*)\) ]] && ! [[ ${BASH_REMATCH[2]} =~ ^($SCOPES)$ ]]; then echo "  الـ scopes: ${SCOPES//|/, }"; fi
    return
  fi
  local subject=${t#*: }
  [ "${#t}" -le 72 ] || fail "$s" "العنوان ${#t} حرفًا، والحد 72"
  if LC_ALL=C grep -q '[^ -~]' <<< "$s"; then fail "$s" "العنوان بالإنجليزية فقط"; fi
  [[ $subject =~ ^[a-z0-9] ]] || fail "$s" "الوصف يبدأ بحرف صغير"
  [[ $subject != *. ]] || fail "$s" "بدون نقطة في النهاية"
  [ "${#subject}" -ge 10 ] || fail "$s" "الوصف قصير جدًا. اكتب ماذا تغيّر"
  if [[ $subject =~ ^(wip|tmp|temp|fix\ bug|update\ code|changes)([^a-z]|$) ]]; then fail "$s" "الوصف عام. اكتب ماذا تغيّر"; fi
  [ -z "$second" ] || fail "$s" "اترك سطرًا فارغًا بعد العنوان"
}

case "${1:-}" in
  message)
    clean=$(tr -d '\r' < "$2" | sed '/^#/d')
    first=$(printf '%s\n' "$clean" | sed -n 1p)
    case "$first" in 'Merge '*) exit 0 ;; esac
    check "$first" "$(printf '%s\n' "$clean" | sed -n 2p)" ;;
  range)
    n=0
    while IFS= read -r sha; do
      case "$(git log -1 --format=%ae "$sha")" in *dependabot*) continue ;; esac
      n=$((n + 1))
      check "$(git log -1 --format=%s "$sha")" "$(git log -1 --format=%B "$sha" | sed -n 2p)"
    done < <(git rev-list --no-merges --reverse "$2..$3")
    [ "$BAD" = 1 ] || echo "✓ $n commits مكتوبة بشكل صحيح" ;;
  *) echo "usage: check-commits.sh message <file> | range <base> <head>"; exit 2 ;;
esac
exit "$BAD"
