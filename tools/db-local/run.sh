#!/usr/bin/env bash
# Base locale pour les tests pgTAP sans la CLI Supabase (2026-12-08) : image supabase/postgres dans
# Docker, migrations rejouées dans l'ordre, puis chaque fichier de supabase/tests.
#   tools/db-local/run.sh            recrée la base, applique les migrations, lance les tests
#   tools/db-local/run.sh tests      relance seulement les tests (base déjà prête)
# Rien ne touche à la production.
set -u
export MSYS_NO_PATHCONV=1
cd "$(dirname "$0")/../.."
IMAGE=supabase/postgres:17.12.0.006
NAME=faitout-db
psqlf() { docker cp "$2" "$NAME:/tmp/f.sql" >/dev/null && docker exec "$NAME" psql -U "$1" -d postgres -v ON_ERROR_STOP=1 -qtAX -f /tmp/f.sql 2>&1; }

if [ "${1:-}" != "tests" ]; then
  docker rm -f "$NAME" >/dev/null 2>&1
  docker run -d --name "$NAME" -e POSTGRES_PASSWORD=postgres "$IMAGE" >/dev/null || exit 1
  for _ in $(seq 1 60); do docker exec "$NAME" pg_isready -U postgres -q 2>/dev/null && break; sleep 1; done
  sleep 3
  out=$(psqlf supabase_admin tools/db-local/bootstrap.sql) || { echo "$out"; exit 1; }
  for f in supabase/migrations/*.sql; do
    out=$(psqlf postgres "$f") || { echo "ÉCHEC $f"; echo "$out" | tail -5; exit 1; }
  done
  echo "Migrations appliquées."
fi

fail=0; total=0
for t in supabase/tests/*.test.sql; do
  out=$(psqlf postgres "$t")
  n=$(echo "$out" | grep -c '^ok ')
  bad=$(echo "$out" | grep -E '^not ok|ERROR|Looks like' )
  total=$((total + n))
  if [ -n "$bad" ]; then fail=1; echo "✗ $t"; echo "$bad" | head -8; else echo "✓ $t ($n)"; fi
done
echo "$total tests réussis."
exit $fail
