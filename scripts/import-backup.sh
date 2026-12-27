#!/usr/bin/env bash
# يستورد نسخة احتياطية من فلاشة أو مجلد إلى النظام على هذا الجهاز
#   bash scripts/import-backup.sh /media/usb/aljazeera-backups/debts-20261226-2300-0a1b2c3d.zip
# ويستورد الملف المشفر المنزّل من Google Drive أيضًا (.zip.enc)، ويطلب كلمة سر التشفير
# يعرض تاريخ النسخة ومجموع الديون ويسأل قبل أن يغيّر شيئًا. الاستعادة نفسها في الأمر restore
set -euo pipefail
# في Git Bash على Windows: لا تغيّر مسارات الحاوية إلى مسارات Windows
export MSYS_NO_PATHCONV=1
file=${1:?اكتب مسار ملف النسخة، مثل /media/usb/aljazeera-backups/debts-20261226-2300-0a1b2c3d.zip}

fail() { echo "✗ لم يتغير شيء. $1"; exit 1; }
app() { docker compose exec -T "$@"; }

[ -f "$file" ] && [ -r "$file" ] || fail "الملف غير موجود: $file"
# المتصفح يضيف إلى الاسم أحيانًا، مثل: debts-20261226-2300-0a1b2c3d (1).zip
name=$(basename "$file" | grep -oE '^debts-[0-9]{8}-[0-9]{4}-[0-9a-f]{8}') || fail "هذا ليس ملف نسخة من النظام: $file"
name="$name.zip"
# المشفر يصبح ملفًا عاديًا داخل النظام أولًا، ثم يُستعاد مثله
stored=$name
case "$file" in *.enc) stored="$name.enc" ;; esac
sum=$(sha256sum < "$file" | cut -d' ' -f1)
file="$(cd "$(dirname "$file")" && pwd)/$(basename "$file")"
cd "$(dirname "$0")/.."

[ -n "$(docker compose ps -q --status running app)" ] \
  || fail "النظام لا يعمل. شغّله أولًا: docker compose up -d --no-build --wait"
there=$(app app sh -c "[ ! -e /data/backups/$stored ] || sha256sum /data/backups/$stored" < /dev/null | cut -d' ' -f1) \
  || fail "في النظام ملف بالاسم نفسه لا يستطيع قراءته. نفّذ هذا ثم أعد الأمر:
docker compose exec -u root app chown app /data/backups/$stored
"
if [ -z "$there" ]; then
  echo "نسخ الملف إلى النظام"
  # بحساب التطبيق، فيستطيع قراءته، ولا يأخذ اسمه إلا كاملًا
  app app sh -c "umask 077; cat > /data/backups/$stored.new && [ \"\$(sha256sum < /data/backups/$stored.new | cut -d' ' -f1)\" = $sum ] \
    && mv /data/backups/$stored.new /data/backups/$stored || { rm -f /data/backups/$stored.new; exit 1; }" < "$file" \
    || fail "لم يُنسخ الملف إلى النظام. هل القرص ممتلئ؟"
elif [ "$there" != "$sum" ]; then
  fail "في النظام ملف بالاسم نفسه ومحتوى مختلف، فأحدهما تالف. استخدم نسخة أخرى"
fi
if [ "$stored" != "$name" ]; then
  # لا تظهر أثناء الكتابة، وتصل إلى الأمر من stdin وليس في سطر الأوامر
  read -rsp "كلمة سر التشفير (لا تظهر أثناء الكتابة): " password && echo
  opened=0
  printf '%s\n' "$password" | app app restore --open "$stored" || opened=$?
  unset password
  # ما بقي منه لا يفيد. الملف الأصلي مكانه
  [ "$opened" = 0 ] || { app app rm -f "/data/backups/$stored" < /dev/null; exit 1; }
fi
# دون -T يطلب Docker نافذة أوامر لا يوفرها Git Bash دائمًا. السؤال والجواب يعملان هكذا أيضًا
app app restore "$name"
