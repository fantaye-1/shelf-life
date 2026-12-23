#!/usr/bin/env bash
# Backs up the ShelfLife database of the running docker compose stack.
#
#   scripts/backup-db.sh
#
# Writes backups/shelflife-<UTC time>.dump (PostgreSQL's compressed custom format), checks that it
# reads back as a ShelfLife database, and keeps the newest 14 backups. Run it from anywhere; it works
# in the shelf-life folder, next to .env.
#   BACKUP_DIR     where backups go (default: backups, inside the shelf-life folder)
#   KEEP_BACKUPS   how many backups to keep (default: 14)
# Backups hold customer and sales data: they are readable by this user only. Copy them off the server
# too (see docs/small-server.md); a backup on the same disk doesn't survive losing the disk.
set -euo pipefail
umask 077
cd "$(dirname "$0")/.."

backup_dir="${BACKUP_DIR:-backups}"
keep="${KEEP_BACKUPS:-14}"
if [[ ! "$keep" =~ ^[1-9][0-9]*$ ]]; then
  echo "KEEP_BACKUPS must be a whole number of 1 or more, not '$keep'." >&2
  exit 2
fi

mkdir -p "$backup_dir"
file="$backup_dir/shelflife-$(date -u +%Y%m%d-%H%M%SZ).dump"
partial="$file.partial"
trap 'rm -f "$partial"' EXIT

# The variables are the database container's own, so this works with any DATABASE_USERNAME.
docker compose exec -T db sh -c 'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" --format=custom' > "$partial"

# A backup that doesn't read back to the end, or has no ShelfLife data in it, is not a backup.
if ! docker compose exec -T db pg_restore --file=/dev/null < "$partial"; then
  echo "The backup doesn't read back; kept nothing." >&2
  exit 1
fi
contents=$(docker compose exec -T db pg_restore --list < "$partial")
if ! grep -q 'TABLE DATA public flyway_schema_history' <<< "$contents"; then
  echo "The backup doesn't look like a ShelfLife database; kept nothing." >&2
  exit 1
fi
mv "$partial" "$file"
echo "Backed up to $file ($(du -h "$file" | cut -f1))."

# Names sort by time, so everything after the newest $keep is older.
find "$backup_dir" -maxdepth 1 -type f -name 'shelflife-*.dump' | sort -r | tail -n "+$((keep + 1))" |
  while IFS= read -r old; do
    rm -f -- "$old"
    echo "Removed old backup $old."
  done
