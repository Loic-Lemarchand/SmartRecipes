# tools/resilience/ui.sh — pilote d'interface pour l'émulateur (adb + uiautomator), à charger avec
# `source tools/resilience/ui.sh`. Les éléments sont trouvés par leur texte ou leur description
# d'accessibilité, comme un utilisateur les lit à l'écran. Chaque vérification compte PASS / FAIL ;
# un échec laisse une capture dans $OUT.
#
#   tap "Importer"            touche l'élément (texte ou description exacts)
#   tap_has "Fichier de"      touche le premier élément qui contient ce texte
#   see "Mes recettes" 10     attend jusqu'à 10 s qu'un texte apparaisse (PASS / FAIL)
#   absent "Cuisson ratée"    vérifie qu'un texte n'est pas affiché
#   typ "Crepes faciles"      tape du texte (ASCII ; les espaces sont gérés)
#   shot nom                  capture d'écran $OUT/nom.png

export MSYS_NO_PATHCONV=1
ADB="${ADB:-/c/Users/loic4/AppData/Local/Android/Sdk/platform-tools/adb.exe}"
OUT="${OUT:-./ui-out}"
mkdir -p "$OUT"
PASS=${PASS:-0}
FAIL=${FAIL:-0}
FAILED=${FAILED:-}

dump() {
  "$ADB" shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  "$ADB" exec-out cat /sdcard/ui.xml 2>/dev/null | tr '>' '\n' > "$OUT/ui.txt"
}

# Centre de l'élément dont le texte ou la description vaut (ou contient, avec $2=has) $1.
center() {
  local line
  if [ "$2" = "has" ]; then
    line=$(grep -F -- "$1" "$OUT/ui.txt" | grep -E 'text="[^"]+"|content-desc="[^"]+"' | head -1)
  else
    line=$(grep -F -e "text=\"$1\"" -e "content-desc=\"$1\"" "$OUT/ui.txt" | head -1)
  fi
  [ -z "$line" ] && return 1
  echo "$line" | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' |
    sed -E 's/bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]"/\1 \2 \3 \4/' |
    awk '{print int(($1+$3)/2), int(($2+$4)/2)}'
}

slug() { echo "$1" | tr -c 'A-Za-z0-9' '_' | cut -c1-40; }
shot() { "$ADB" exec-out screencap -p > "$OUT/$1.png"; }

ok() { PASS=$((PASS + 1)); echo "  PASS $1"; }
ko() {
  FAIL=$((FAIL + 1)); FAILED="$FAILED|$1"
  echo "  FAIL $1"
  shot "fail-$(slug "$1")"
}

# Attend qu'un élément soit affiché, en le cherchant aussi plus bas dans la page si besoin.
find_el() {
  local wait="${3:-6}" i=0 c
  while [ $i -lt "$wait" ]; do
    dump
    c=$(center "$1" "$2") && { echo "$c"; return 0; }
    sleep 1; i=$((i + 1))
  done
  return 1
}

tap() {
  local c
  c=$(find_el "$1" "" "${2:-6}") || { ko "élément introuvable : $1"; return 1; }
  "$ADB" shell input tap $c; sleep "${3:-1}"
}

tap_has() {
  local c
  c=$(find_el "$1" has "${2:-6}") || { ko "élément introuvable : $1"; return 1; }
  "$ADB" shell input tap $c; sleep "${3:-1}"
}

long_press() {
  local c
  c=$(find_el "$1" "" 6) || { ko "élément introuvable : $1"; return 1; }
  set -- $c
  "$ADB" shell input swipe "$1" "$2" "$1" "$2" 900; sleep 1
}

see() {
  if find_el "$1" has "${2:-8}" >/dev/null; then ok "affiché : $1"; else ko "absent : $1"; fi
}

absent() {
  dump
  if grep -qF -- "$1" "$OUT/ui.txt"; then ko "affiché à tort : $1"; else ok "non affiché : $1"; fi
}

has_text() { dump; grep -qF -- "$1" "$OUT/ui.txt"; }

typ() { "$ADB" shell input text "$(echo "$1" | sed 's/ /%s/g; s/[()&;<>|*]/\\&/g')"; sleep 0.5; }
key() { "$ADB" shell input keyevent "$@"; sleep 0.5; }
back() { key KEYCODE_BACK; sleep 0.5; }
home() { key KEYCODE_HOME; }
scroll_down() { "$ADB" shell input swipe 540 1700 540 600 300; sleep 0.8; }
scroll_up() { "$ADB" shell input swipe 540 600 540 1700 300; sleep 0.8; }
app() { "$ADB" shell am start -n com.smartrecipes/com.smartrecipes.mobile.MainActivity >/dev/null 2>&1; sleep "${1:-3}"; }

# Plantages et ANR de l'application depuis le dernier `crash_reset`.
crash_reset() { "$ADB" logcat -c; }
crash_check() {
  local n
  n=$("$ADB" logcat -d -b crash 2>/dev/null | grep -c "com.smartrecipes")
  n=$((n + $("$ADB" logcat -d 2>/dev/null | grep -cE "ANR in com.smartrecipes|FATAL EXCEPTION.*com.smartrecipes")))
  if [ "$n" -eq 0 ]; then ok "aucun plantage : $1"; else ko "plantage : $1"; "$ADB" logcat -d -b crash > "$OUT/crash-$(slug "$1").txt"; fi
}

summary() {
  echo "== $PASS PASS, $FAIL FAIL"
  [ -n "$FAILED" ] && echo "$FAILED" | tr '|' '\n' | sed '/^$/d; s/^/   - /'
}
