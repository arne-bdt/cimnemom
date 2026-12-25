#!/bin/sh
# Write a backup of all databases into a new directory. The services can continue to operate.
# [impl->dsn~backup~1]
. /scripts/lib.sh
name="$(date -u +%Y%m%dT%H%M%SZ)"
new="$directory/$name.incomplete"
[ ! -e "$new" ] && [ ! -e "$directory/$name" ] || fail "The backup $name exists. Try again."
trap 'rm -rf "$new"' EXIT
trap 'exit 1' INT TERM
mkdir "$new"
databases | while read -r database host user; do
  connect "$database" "$host" "$user"
  echo "Save the database $database"
  # The contents are already compressed. Thus a low level is sufficient.
  pg_dump --format=custom --compress=zstd:1 --file="$new/$database.dump" "$database"
  # Read the complete file again.
  pg_restore --file=/dev/null "$new/$database.dump"
done
(cd "$new" && sha256sum -- *.dump > SHA256SUMS)
sync
mv "$new" "$directory/$name"
echo "The backup is complete: $name ($(du -sh "$directory/$name" | cut -f 1))"
