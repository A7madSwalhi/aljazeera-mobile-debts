#!/usr/bin/env bash
# ينسخ آخر نسخة احتياطية من النظام إلى مجلد خارج الجهاز، مثل فلاشة
#   bash scripts/copy-backup.sh /media/usb/aljazeera-backups
# يُشغّل كل ساعة من جدولة الجهاز. إذا كانت النسخة موجودة وسليمة لا يفعل شيئًا، ولا يحذف شيئًا أبدًا
set -euo pipefail
umask 077
# في Git Bash على Windows: لا تغيّر مسارات الحاوية إلى مسارات Windows
export MSYS_NO_PATHCONV=1
folder=${1:?اكتب المجلد، مثل /media/usb/aljazeera-backups}
case $folder in /*) ;; *) echo "اكتب مسار المجلد كاملًا: $folder"; exit 1 ;; esac
cd "$(dirname "$0")/.."

# السطر نفسه على الشاشة وفي backups/copy.log، لأن الجدولة لا تعرض شيئًا
say() { mkdir -p backups; echo "$(date '+%d/%m/%Y %H:%M') $1" | tee -a backups/copy.log; }
fail() { say "✗ $1"; exit 1; }
app() { docker compose exec -T app "$@" < /dev/null; }

# لا يُنشأ المجلد هنا: إذا كانت الفلاشة مفصولة تذهب النسخة إلى قرص الجهاز نفسه دون أن ينتبه أحد
[ -d "$folder" ] || fail "المجلد غير موجود. هل الفلاشة موصولة؟ $folder"

names=$(app ls -1 /data/backups) || fail "النظام لا يعمل، فلم تُنسخ النسخة"
name=$(grep -E '^debts-[0-9]{8}-[0-9]{4}-[0-9a-f]{8}\.zip$' <<< "$names" | sort | tail -1) \
  || fail "لا توجد نسخة احتياطية في النظام بعد"
sum=$(app sha256sum "/data/backups/$name" | cut -d' ' -f1) && [ -n "$sum" ] || fail "لا يمكن قراءة $name"
same() { [ -f "$1" ] && [ "$(sha256sum < "$1" | cut -d' ' -f1)" = "$sum" ]; }

# النظام يحذّر ADMIN إذا مر يومان دون هذه العلامة
mark() { app touch /data/backups/last-copy || fail "نُسخت $name، لكن النظام لم يسجل ذلك"; }

if same "$folder/$name"; then
  mark
  echo "موجودة وسليمة: $name"
  exit 0
fi

part="$folder/$name.part"
trap 'rm -f "$part"' EXIT
app cat "/data/backups/$name" > "$part" || fail "لم تكتمل. هل الفلاشة ممتلئة أو فُصلت؟ $name"
sync "$part" 2>/dev/null || sync || fail "لم تُحفظ على الفلاشة: $name"
same "$part" || fail "الملف المنسوخ لا يطابق الأصل: $name"
mv -f "$part" "$folder/$name"
mark
say "✓ نُسخت $name"
