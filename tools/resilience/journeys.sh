#!/usr/bin/env bash
# tools/resilience/journeys.sh — parcours d'un vrai utilisateur sur l'émulateur, contre la pile
# locale (voir docs/setup-checklist.md, « Trying the app against the local stack »).
#   bash tools/resilience/journeys.sh login library editor ...   (parcours choisis)
#   bash tools/resilience/journeys.sh all
# Les identifiants de test viennent de supabase/seed.sql (pile locale uniquement).

cd "$(dirname "$0")/../.." || exit 1
OUT="${OUT:-./tools/resilience/out}"
source tools/resilience/ui.sh

SEED_EMAIL=$(sed -n 6,12p supabase/seed.sql | grep -o "'[^']*@[^']*'" | head -1 | tr -d "'")
SEED_PASSWORD=$(grep -o "crypt('[^']*'" supabase/seed.sql | head -1 | sed "s/crypt('//; s/'//")
SQL() { supabase db query --read-only "$1" 2>/dev/null | grep -E '"[a-z_]+":' ; }

clear_field() { "$ADB" shell input keycombination 113 29 2>/dev/null; key KEYCODE_DEL; }
to_library() {
  local i
  for i in 1 2 3 4; do has_text "Mes recettes" && return 0; back; done
  app; has_text "Mes recettes"
}

j_login() {
  echo "# Connexion"
  "$ADB" shell pm clear com.smartrecipes >/dev/null
  "$ADB" shell pm grant com.smartrecipes android.permission.POST_NOTIFICATIONS
  app 5
  see "Se connecter"
  tap "E-mail"; typ "$SEED_EMAIL"
  tap "Mot de passe"; typ "mauvais-mot-de-passe"
  tap "Se connecter" 6 4
  see "E-mail ou mot de passe incorrect"
  tap "Mot de passe"; clear_field; typ "$SEED_PASSWORD"
  tap "Se connecter" 6 6
  see "Mes recettes" 15
  crash_check "connexion"
}

new_recipe() { # $1 titre, $2.. ingrédients (le dernier argument : une étape)
  local title="$1"; shift
  tap "Écrire une recette" 6 2
  tap "Titre"; typ "$title"
  tap "Ajouter un ingrédient ou en coller plusieurs"
  while [ $# -gt 1 ]; do typ "$1"; key KEYCODE_ENTER; shift; done
  scroll_down
  tap "Ajouter une étape ou en coller plusieurs"; typ "$1"; key KEYCODE_ENTER
  tap "Enregistrer" 6 3
}

ALICE="11111111-1111-4111-8111-111111111111"

j_offline() {
  echo "# Hors ligne puis reconnexion"
  tab "Recettes"
  offline
  new_recipe "Soupe hors ligne" "1 l de bouillon" "2 carottes" "Cuire 20 minutes."
  see "Soupe hors ligne"
  # Modifier une recette existante : favori.
  tap_scroll "Crème brûlée" 3; tap "Ajouter aux favoris"; see "Retirer des favoris"; back
  tab "Recettes"
  # Cuisson d'un texte sans réseau : l'IA est injoignable, analyse locale de repli.
  tap "Importer une recette" 6 2
  tap "Texte de la recette"
  typ "Salade hors ligne"; key KEYCODE_ENTER; typ "Ingredients"; key KEYCODE_ENTER
  typ "1 salade"; key KEYCODE_ENTER; typ "2 tomates"; key KEYCODE_ENTER; typ "Preparation"; key KEYCODE_ENTER
  typ "Laver et couper la salade et les tomates."
  tap "Lancer la cuisson" 6 4
  tab "Recettes"
  sleep 30
  see "Salade hors ligne" 30
  absent "Cuisson ratée"
  online
  sleep 30
  local rows
  rows=$(SQL "select title from public.recipes where owner_id = '$ALICE' and deleted_at is null and title in ('Soupe hors ligne', 'Salade hors ligne')")
  echo "$rows" | grep -q "Soupe hors ligne" && ok "serveur : recette créée hors ligne reçue" || ko "serveur : recette créée hors ligne absente"
  echo "$rows" | grep -q "Salade hors ligne" && ok "serveur : recette cuite hors ligne reçue" || ko "serveur : recette cuite hors ligne absente"
  SQL "select s.is_favorite from public.user_recipe_state s join public.recipes r on r.id = s.recipe_id where r.owner_id = '$ALICE' and r.title = 'Crème brûlée' and r.deleted_at is null" |
    grep -q true && ok "serveur : favori posé hors ligne reçu" || ko "serveur : favori posé hors ligne absent"
  crash_check "hors ligne"
}

j_editor_guard() {
  echo "# Éditeur : quitter sans enregistrer"
  tab "Recettes"
  tap "Écrire une recette" 6 2
  tap "Titre"; typ "Brouillon a ne pas perdre"
  back
  see "Abandonner la recette ?"
  tap "Continuer la saisie"
  see "Brouillon a ne pas perdre"
  tap "Retour"
  see "Abandonner la recette ?"
  tap "Abandonner" 6 2
  see "Mes recettes"
  absent "Brouillon a ne pas perdre"
  # Sans saisie : on sort directement.
  tap "Écrire une recette" 6 2; back
  see "Mes recettes"
  crash_check "éditeur"
}

j_kill_editor() {
  echo "# Éditeur : application tuée en arrière-plan pendant la saisie"
  tab "Recettes"
  tap "Écrire une recette" 6 2
  tap "Titre"; typ "Saisie avant arret"
  home; sleep 2
  "$ADB" shell am kill com.smartrecipes; sleep 2
  app 5
  if has_text "Saisie avant arret"; then ok "saisie retrouvée après l'arrêt du processus"; else ko "saisie perdue après l'arrêt du processus"; fi
  tab "Recettes"
  crash_check "arrêt du processus (éditeur)"
}

j_kill_cooking() {
  echo "# Cuisson par l'IA : application tuée pendant l'analyse"
  tab "Recettes"
  curl -s "http://localhost:8787/__mode?m=slow&delay=20000" >/dev/null
  tap "Importer une recette" 6 2
  tap "Texte de la recette"
  typ "Tarte apres arret du processus"; key KEYCODE_ENTER; typ "200 g de farine, 100 g de beurre, cuire 30 minutes."
  tap "Lancer la cuisson" 6 3
  home; sleep 3
  "$ADB" shell am kill com.smartrecipes
  sleep 45
  curl -s "http://localhost:8787/__mode?m=ok" >/dev/null
  app 5
  sleep 10
  absent "Cuisson ratée"
  local n
  n=$(SQL "select count(*) as n from public.recipes where owner_id = '$ALICE' and deleted_at is null and title = 'Crêpes du faux Gemini' and created_at > now() - interval '3 minutes'" | grep -o '[0-9]\+' | head -1)
  [ "${n:-0}" -le 1 ] && ok "pas de doublon après l'arrêt (recettes : ${n:-0})" || ko "doublon après l'arrêt du processus (recettes : $n)"
  crash_check "arrêt du processus (cuisson)"
}

j_ai_errors() {
  echo "# IA en panne : erreurs 500, quota 429, réponse illisible"
  local m
  for m in error500 error429 garbage; do
    to_library
    curl -s "http://localhost:8787/__mode?m=$m" >/dev/null
    tap "Importer une recette" 6 2
    tap "Texte de la recette"
    typ "Essai $m"; key KEYCODE_ENTER; typ "Ingredients"; key KEYCODE_ENTER; typ "3 pommes"; key KEYCODE_ENTER
    typ "Preparation"; key KEYCODE_ENTER; typ "Couper les pommes et les cuire."
    tap "Lancer la cuisson" 6 4
    to_library
    sleep 15
    if has_text "Essai $m"; then ok "IA $m : recette tirée par l'analyse locale"; else ko "IA $m : aucune recette"; fi
  done
  curl -s "http://localhost:8787/__mode?m=ok" >/dev/null
  crash_check "IA en panne"
}

j_doze() {
  echo "# Économie d'énergie (Doze) pendant une cuisson par l'IA"
  tab "Recettes"
  curl -s "http://localhost:8787/__mode?m=slow&delay=8000" >/dev/null
  tap "Importer une recette" 6 2
  tap "Texte de la recette"; typ "Gateau pendant Doze, 200 g de sucre, 3 oeufs, cuire 40 minutes."
  tap "Lancer la cuisson" 6 2
  home
  "$ADB" shell dumpsys deviceidle force-idle >/dev/null
  sleep 40
  "$ADB" shell dumpsys deviceidle unforce >/dev/null
  curl -s "http://localhost:8787/__mode?m=ok" >/dev/null
  app 5; sleep 5
  absent "Cuisson ratée"
  crash_check "Doze"
}

j_monkey() {
  echo "# Utilisateur au hasard : 3000 gestes (monkey)"
  tab "Recettes"
  # Ni gestes système ni volet des réglages rapides : le monkey y coupait le réseau (mode avion).
  "$ADB" shell monkey -p com.smartrecipes --throttle 150 --pct-syskeys 0 --pct-appswitch 0 --pct-nav 0 \
    --pct-majornav 0 -s 4242 -v 3000 > "$OUT/monkey.txt" 2>&1
  "$ADB" shell cmd connectivity airplane-mode disable
  if grep -qE "^// CRASH|^// NOT RESPONDING" "$OUT/monkey.txt"; then ko "monkey : plantage (voir $OUT/monkey.txt)"; else ok "monkey : 3000 gestes sans plantage"; fi
  crash_check "monkey"
}

# Écran par écran sans réseau : l'app ne doit jamais planter, seulement prévenir.
j_offline_tour() {
  echo "# Tour de tous les écrans hors ligne"
  tab "Recettes"
  offline
  crash_reset
  tap_scroll "Gratin dauphinois UI" 3; see "Connexion nécessaire pour la communauté"
  tap "Plus d’actions" 4 1 && tap_has "Exporter" 4 4 && see "prête à partager" && back
  crash_check "fiche et export hors ligne"
  tab "Communauté"; sleep 2; crash_check "Communauté hors ligne"
  tap_has "Découvrir" 4 3; crash_check "Découvrir hors ligne"
  tab "Réglages"; tap_has "Pseudo public" 4 2; shot pseudo-offline; ensure_app; back
  crash_check "Réglages et pseudo hors ligne"
  tap_has "Appareils connectés" 4 3; shot devices-offline; back; crash_check "appareils hors ligne"
  tab "Courses"; tap "Ranger avec l’IA" 4 4; crash_check "rangement IA hors ligne"
  tap "Planning de la semaine" 4 3; shot planning-offline; back; crash_check "planning hors ligne"
  tab "Collections"; shot collections-offline; crash_check "collections hors ligne"
  tab "Recettes"; tap "Mon frigo" 4 2; shot fridge-offline; back; crash_check "frigo hors ligne"
  tab "Recettes"; tap "Importer une recette" 6 2; tap_has "Lien web" 4 1; tap_has "Lien de la recette" 4 1
  typ "https://example.com/recette"; tap "Lancer la cuisson" 6 6; crash_check "import de lien hors ligne"
  online
  tab "Recettes"
  crash_check "retour en ligne"
}

case "$1" in
  all) set -- login editor_guard offline kill_editor kill_cooking ai_errors doze monkey ;;
esac
crash_reset
for j in "$@"; do "j_$j"; done
summary
