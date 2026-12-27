# shellcheck shell=bash
# قراءة ملف .env وتغييره، لباقي السكربتات. المتغير الذي يقرؤه docker compose نفسه يختار ملفًا آخر
settings=${COMPOSE_ENV_FILES:-.env}

get() { tr -d '\r' < "$settings" | sed -n "s/^$1=//p" | tail -1; }

# يحذف الأسماء ثم يضيف الأسطر:  change "NAME1|NAME2" "NAME1=value"
change() {
  (umask 077; { tr -d '\r' < "$settings" | grep -vE "^($1)=" || true; printf '%s\n' "${@:2}"; } > "$settings.new")
  mv "$settings.new" "$settings"
}
