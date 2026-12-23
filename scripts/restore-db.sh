#!/usr/bin/env bash
# Puts a backup made by scripts/backup-db.sh back into the running docker compose stack.
#
#   scripts/restore-db.sh backups/shelflife-20261222-080000Z.dump        # asks first
#   scripts/restore-db.sh backups/shelflife-20261222-080000Z.dump --yes  # no question (scripts)
#
# The backup is loaded into a new database first, so a damaged backup changes nothing. Only when it
# loaded completely is it swapped in, and the current database is kept under another name
# (shelflife_before_restore_<UTC time>) until you drop it. The API is stopped during the restore and
# started again afterwards; on start it applies any newer migrations to the restored data.
set -euo pipefail

usage() { echo "Usage: $0 <backup file> [--yes]" >&2; exit 2; }
[[ $# -ge 1 && $# -le 2 ]] || usage
[[ $# -eq 1 || "$2" == "--yes" ]] || usage
[[ -f "$1" && -r "$1" ]] || { echo "No readable backup file at '$1'." >&2; exit 2; }
file="$(cd "$(dirname "$1")" && pwd)/$(basename "$1")"
cd "$(dirname "$0")/.."

docker compose exec -T db pg_restore --file=/dev/null < "$file" &&
  contents=$(docker compose exec -T db pg_restore --list < "$file") || {
  echo "'$1' is not a complete PostgreSQL backup." >&2
  exit 1
}
if ! grep -q 'TABLE DATA public flyway_schema_history' <<< "$contents"; then
  echo "'$1' is not a ShelfLife backup." >&2
  exit 1
fi

if [[ $# -eq 1 ]]; then
  echo "This replaces everything in ShelfLife with the backup $1."
  echo "The current data is kept in a separate database until you drop it."
  read -r -p "Type restore to go on: " answer
  [[ "$answer" == "restore" ]] || { echo "Nothing changed."; exit 1; }
fi

stamp=$(date -u +%Y%m%d_%H%M%S)
docker compose stop api
trap 'docker compose start api' EXIT

# Load into a fresh database; if any part fails, the single transaction leaves it empty and the
# live database untouched.
docker compose exec -T db sh -c '
  dropdb -U "$POSTGRES_USER" --if-exists "${POSTGRES_DB}_restore" &&
  createdb -U "$POSTGRES_USER" "${POSTGRES_DB}_restore"'
docker compose exec -T db sh -c '
  pg_restore -U "$POSTGRES_USER" -d "${POSTGRES_DB}_restore" --no-owner --exit-on-error --single-transaction' < "$file"

# Swap the two in one transaction: either both renames happen or neither does.
docker compose exec -T db sh -c '
  psql -U "$POSTGRES_USER" -d postgres -v ON_ERROR_STOP=1 -q -c "
    ALTER DATABASE \"$POSTGRES_DB\" RENAME TO \"${POSTGRES_DB}_before_restore_$1\";
    ALTER DATABASE \"${POSTGRES_DB}_restore\" RENAME TO \"$POSTGRES_DB\";"' sh "$stamp"

echo "Restored $1."
echo "The data from before is kept as database shelflife_before_restore_$stamp. Once ShelfLife looks"
echo "right, drop it with: docker compose exec db sh -c 'dropdb -U \"\$POSTGRES_USER\" shelflife_before_restore_$stamp'"
