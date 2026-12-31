#!/bin/sh
# Replace all databases with the content of a backup. The services must not operate.
# The old databases stay under a different name until the next restore.
# [impl->dsn~restore~1]
. /scripts/lib.sh
name="${1:-}"
if [ -z "$name" ]; then
  echo "Enter the name of a backup:"
  for item in "$directory"/*/SHA256SUMS; do [ -e "$item" ] && basename "$(dirname "$item")"; done
  exit 1
fi
echo "$name" | grep -Eq '^[0-9]{8}T[0-9]{6}Z$' || fail "The name of a backup has the form 20260101T120000Z."
from="$directory/$name"
[ -f "$from/SHA256SUMS" ] || fail "There is no complete backup $name."
(cd "$from" && sha256sum -c -s SHA256SUMS) || fail "The backup $name is damaged. The data did not change."

must_be_free() {
  # The automatic cleaning of PostgreSQL is not a service. PostgreSQL stops it itself when a database gets a different name.
  used=$(psql -d postgres -Atc "SELECT count(*) FROM pg_stat_activity WHERE datname = '$1' AND backend_type IS DISTINCT FROM 'autovacuum worker'")
  [ "$used" = 0 ] || fail "A service uses the database $1. Stop the services first. The data did not change."
}

# First, examine all databases. Then no database changes if there is a problem.
databases > /tmp/databases
while read -r database host user; do
  [ -f "$from/$database.dump" ] || fail "The backup $name does not contain the database $database. The data did not change."
  connect "$database" "$host" "$user"
  must_be_free "$database"
done < /tmp/databases
for dump in "$from"/*.dump; do
  grep -q "^$(basename "$dump" .dump) " /tmp/databases || echo "Warning: this command does not restore $(basename "$dump"). To restore it, start the command with the file compose.login.yaml."
done

while read -r database host user; do
  connect "$database" "$host" "$user"
  echo "Load the database $database"
  dropdb --if-exists --maintenance-db=postgres "${database}_new"
  createdb --maintenance-db=postgres --template=template0 "${database}_new"
  pg_restore --exit-on-error --no-owner --jobs=2 --dbname="${database}_new" "$from/$database.dump" || fail "The backup is not correct. The data did not change."
  psql -q -d "${database}_new" -c "ANALYZE"
done < /tmp/databases

# All data is in the new databases. Only now, exchange the names. A service can have started since the first test.
while read -r database host user; do
  connect "$database" "$host" "$user"
  must_be_free "$database"
done < /tmp/databases
while read -r database host user; do
  connect "$database" "$host" "$user"
  dropdb --if-exists --maintenance-db=postgres "${database}_before_restore"
  # The two changes are one transaction.
  psql -q -v ON_ERROR_STOP=1 -d postgres --single-transaction \
    -c "ALTER DATABASE \"$database\" RENAME TO \"${database}_before_restore\"" -c "ALTER DATABASE \"${database}_new\" RENAME TO \"$database\"" \
    || fail "The database $database did not change, because a service uses it. Stop the services, and then restore again."
done < /tmp/databases
echo "The data of the backup $name is active. Start the services again."
