#!/usr/bin/env bash
# ينشئ على GitHub: الـ labels والـ milestones وissue لكل ملف في stories/، ويضبط الدمج والـ hooks
# آمن للتشغيل أكثر من مرة: لا يكرر issue موجودة.
# الاستخدام:  bash scripts/github-setup.sh [--dry-run]
set -euo pipefail
cd "$(dirname "$0")/.."

DRY=0
[ "${1:-}" = "--dry-run" ] && DRY=1

field() { tr -d '\r' < "$2" | awk -v k="$1: " 'index($0, k) == 1 { print substr($0, length(k) + 1); exit }'; }
body()  { tr -d '\r' < "$1" | awk 'n >= 2 { print } /^---$/ { n++ }'; }

if [ "$DRY" = 1 ]; then
  for f in stories/S-*.md; do
    echo "[$(field id "$f")] $(field title "$f") | $(field labels "$f") | $(field milestone "$f")"
  done
  exit 0
fi

command -v gh >/dev/null || { echo "ثبّت GitHub CLI أولًا: https://cli.github.com"; exit 1; }
gh auth status >/dev/null 2>&1 || { echo "سجّل الدخول أولًا: gh auth login"; exit 1; }
REPO=$(gh repo view --json nameWithOwner --jq .nameWithOwner)
echo "المستودع: $REPO"

label() { gh label create "$1" --color "$2" --description "$3" --force >/dev/null; }
label "type: feature"          "24573A" "ميزة جديدة"
label "type: bug"              "8A2B1B" "سلوك خاطئ"
label "type: enhancement"      "B78A3C" "تحسين على موجود"
label "type: chore"            "5A5340" "بنية وأدوات"
label "epic: foundation"       "17402F" "التأسيس"
label "epic: auth"             "17402F" "الدخول والمستخدمون"
label "epic: customers"        "17402F" "الزبائن"
label "epic: products"         "17402F" "السلع"
label "epic: invoices"         "17402F" "الفواتير"
label "epic: payments"         "17402F" "الدفعات"
label "epic: tracking"         "17402F" "المتابعة"
label "epic: reports"          "17402F" "التقارير"
label "epic: operations"       "17402F" "التشغيل والجودة"
label "priority: must"         "7F3D12" "أساسية"
label "priority: should"       "D9B877" "مهمة"
label "priority: could"        "E6DBC0" "اختيارية"
label "status: in-progress"    "0E5A8A" "قيد العمل"
label "status: in-review"      "5B3E8C" "بانتظار المراجعة"
label "status: blocked"        "8A2B1B" "متوقفة"
label "status: needs-decision" "8A2B1B" "تنتظر قرار صاحب المشروع"
echo "الـ labels جاهزة"

HAVE=$(gh api --paginate "repos/$REPO/milestones?state=all&per_page=100" --jq '.[].title')
for f in stories/S-*.md; do field milestone "$f"; done | sort -u | while IFS= read -r m; do
  grep -Fxq -- "$m" <<< "$HAVE" || gh api "repos/$REPO/milestones" -f title="$m" >/dev/null
done
echo "الـ milestones جاهزة"

TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
list() { gh issue list --state all --limit 1000 --json number,title --jq '.[] | "\(.number)\t\(.title)"' > "$TMP/issues"; }
number() { awk -F '\t' -v p="[$1] " 'index($2, p) == 1 { print $1; exit }' "$TMP/issues"; }

list
: > "$TMP/new"
for f in stories/S-*.md; do
  id=$(field id "$f")
  if [ -n "$(number "$id")" ]; then echo "موجودة: $id"; continue; fi
  body "$f" > "$TMP/body"
  set --
  OLD=$IFS; IFS=','
  for l in $(field labels "$f"); do set -- "$@" --label "${l# }"; done
  IFS=$OLD
  url=$(gh issue create --title "[$id] $(field title "$f")" --body-file "$TMP/body" --milestone "$(field milestone "$f")" "$@")
  printf '%s\t[%s] \n' "${url##*/}" "$id" >> "$TMP/issues"
  echo "$id" >> "$TMP/new"
  echo "أُنشئت: $id  $url"
  sleep 1
done

# ربط "تعتمد على" بأرقام الـ issues الحقيقية
while IFS= read -r id; do
  body "stories/$id.md" > "$TMP/body"
  grep -q '^- S-[0-9]*$' "$TMP/body" || continue
  awk -F '\t' 'NR == FNR { if (match($2, /^\[S-[0-9]+\]/)) n[substr($2, 2, RLENGTH - 2)] = $1; next }
       /^- S-[0-9]+$/ { d = substr($0, 3); if (d in n) { print "- #" n[d] " (" d ")"; next } } { print }' "$TMP/issues" "$TMP/body" > "$TMP/linked"
  gh issue edit "$(number "$id")" --body-file "$TMP/linked" >/dev/null
done < "$TMP/new"

if git ls-remote --exit-code --heads origin develop >/dev/null 2>&1; then
  gh repo edit --default-branch develop >/dev/null
  echo "الفرع الافتراضي: develop"
else
  echo "تنبيه: ارفع فرع develop ثم شغّل السكربت مرة ثانية ليصبح الافتراضي"
fi
gh api -X PATCH "repos/$REPO" -F allow_squash_merge=true -F allow_merge_commit=true -F allow_rebase_merge=false \
  -F delete_branch_on_merge=true -f squash_merge_commit_title=PR_TITLE -f squash_merge_commit_message=BLANK >/dev/null
git config core.hooksPath .githooks

# الحماية مجانية للمستودع العام، وتحتاج Pro للخاص
protect() {
  gh api -X PUT "repos/$REPO/branches/$1/protection" --input - >/dev/null 2>&1 <<'JSON'
{
  "required_status_checks": { "strict": false, "contexts": ["Commits and changes", "Scope", "Database", "Backend tests", "Frontend tests", "Docker image"] },
  "enforce_admins": true,
  "required_pull_request_reviews": { "required_approving_review_count": 0 },
  "restrictions": null,
  "allow_force_pushes": false,
  "allow_deletions": false
}
JSON
}
for b in master develop; do
  if protect "$b"; then echo "الفرع $b محمي: لا دمج قبل نجاح الفحوص"
  else echo "تنبيه: لم تُفعّل حماية $b. مجانية للمستودع العام فقط، والفرع يجب أن يكون مرفوعًا"; fi
done
echo "إعدادات الدمج وفحص الـ commits المحلي جاهزة"
echo "انتهى. عدد الـ stories الجديدة: $(wc -l < "$TMP/new" | tr -d ' ')"
