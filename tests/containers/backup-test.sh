#!/bin/sh
# Test the backup and the restore: write a backup, change the data, restore, and compare. The system must operate.
# With the file compose.login.yaml in COMPOSE_FILE, it also tests the database of the login.
# [utest->dsn~backup~1]
# [utest->dsn~restore~1]
set -eu
url="http://localhost:${CIMNEMOM_PORT:-8080}"
name="backup-$(date +%s)"
sql() { docker compose exec -T "$1" psql -U "$2" -Atc "$3" < /dev/null | tr -d '\r'; }
if docker compose config --services | grep -qx login; then services="nmm store login"; else services="nmm store"; fi
# The number of rows and a checksum of each table, thus also of the changes and the snapshots.
content() {
  for table in $(sql "$1" "$2" "SELECT format('%I.%I', schemaname, tablename) FROM pg_tables WHERE schemaname NOT IN ('pg_catalog', 'information_schema') ORDER BY 1"); do
    echo "$table $(sql "$1" "$2" "SELECT count(*), md5(string_agg(row, '' ORDER BY row)) FROM (SELECT md5(t::text) AS row FROM $table t) x")"
  done
}
change() { sql database cimnemom "CREATE TABLE IF NOT EXISTS public.backup_test (value text)" > /dev/null 2>&1; sql database cimnemom "INSERT INTO public.backup_test VALUES ('$1')" > /dev/null; }
rejected() {
  if text=$(docker compose run --rm restore "$1" < /dev/null 2>&1); then echo "The restore of $1 must not succeed"; exit 1; fi
  echo "$text" | grep -q "$2" || { echo "$text"; exit 1; }
}
count() {
  curl -fsS -H "Accept: text/csv" --data-urlencode "query=SELECT (COUNT(*) AS ?n) { GRAPH <urn:test:g> { ?s ?p ?o } }" "$url/$name/sparql" | tr -d '\r' | tail -1
}
insert() { curl -fsS -o /dev/null -X POST -H "Content-Type: application/sparql-update" --data "INSERT DATA { GRAPH <urn:test:g> { <urn:test:a> <urn:test:p> $1 } }" "$url/$name/update"; }
# [utest->dsn~unsaved-contents~2]
unsaved() { sql database cimnemom "SELECT count(*) FROM store.unsaved_content u JOIN store.dataset d ON d.id = u.dataset WHERE d.name = '$name'"; }

if [ "$services" = "nmm store" ]; then
  curl -fsS -X PUT "$url/datasets/$name?type=STUDY"
  insert "1, 2"
  # A large graph of a temporary branch. The database contains it, but not its commit.
  branch=$(curl -fsS -H "Content-Type: application/json" --data '{"from":"main","temporary":true}' "$url/$name/version/branches" | sed 's/.*"name" *: *"\([^"]*\)".*/\1/')
  seq 1 2000 | sed 's/.*/<urn:test:s&> <urn:test:p> "&" ./' |
    curl -fsS -o /dev/null -X PUT -H "Content-Type: application/n-triples" --data-binary @- "$url/$name/data?graph=urn:test:large&branch=$branch"
  test "$(unsaved)" = 1
fi
change before
save() { docker compose run --rm backup < /dev/null | tr -d '\r' | sed -n 's/^The backup is complete: \([^ ]*\).*/\1/p'; }
# The services operate during this backup.
backup=$(save)
test -n "$backup"
# A backup contains names and passwords of users. Only its owner can read it.
test "$(docker compose run --rm --entrypoint stat backup -c %a "/backups/$backup" < /dev/null | tr -d '\r')" = 700

# These requests must change nothing.
rejected "$backup" "Stop the services first"
rejected ../x "The name of a backup has the form"
rejected 20000101T000000Z "There is no complete backup"
rejected "" "$backup"

if [ "$services" = "nmm store" ]; then insert 3; test "$(count)" = 3; fi
# shellcheck disable=SC2086
docker compose stop $services
# The unsaved work disappears with the store.
if [ "$services" = "nmm store" ]; then test "$(unsaved)" = 0; fi
# Nothing changes during this backup. Thus each table must be equal after the restore.
last=$(save)
saved="$(content database cimnemom)"
echo "$saved" | grep -q "^store.event [1-9]"
change after
# A damaged file.
docker compose run --rm --entrypoint sh backup -c "cp -r /backups/$backup /backups/20000101T000001Z && printf x >> /backups/20000101T000001Z/cimnemom.dump" < /dev/null
rejected 20000101T000001Z "is damaged"
docker compose run --rm --entrypoint rm backup -r /backups/20000101T000001Z < /dev/null
if [ "$services" != "nmm store" ]; then
  login="$(content login-database keycloak)"
  sql login-database keycloak "UPDATE realm SET name = 'wrong' WHERE name = 'cimnemom'"
fi
# The automatic cleaning of PostgreSQL operates during the restore. It is not a service, thus it must not stop the restore.
cleaning() { sql database cimnemom "SELECT count(*) FROM pg_stat_activity WHERE datname = 'cimnemom' AND backend_type = 'autovacuum worker'"; }
sql database cimnemom "CREATE TABLE public.backup_cleaning WITH (autovacuum_vacuum_threshold = 10, autovacuum_vacuum_cost_delay = 100, autovacuum_vacuum_cost_limit = 1) AS SELECT n, repeat('x', 500) AS value FROM generate_series(1, 200000) n" > /dev/null
sql database cimnemom "DELETE FROM public.backup_cleaning WHERE n % 2 = 0" > /dev/null
sql database cimnemom "ALTER SYSTEM SET autovacuum_naptime = '1s'" > /dev/null
sql database cimnemom "SELECT pg_reload_conf()" > /dev/null
seconds=0
until [ "$(cleaning)" != 0 ]; do seconds=$((seconds + 1)); test "$seconds" -lt 90; sleep 1; done
docker compose run --rm restore "$last" < /dev/null
sql database cimnemom "ALTER SYSTEM RESET autovacuum_naptime" > /dev/null
sql database cimnemom "SELECT pg_reload_conf()" > /dev/null
test "$saved" = "$(content database cimnemom)"
if [ "$services" != "nmm store" ]; then
  test "$(sql login-database keycloak "SELECT count(*) FROM realm WHERE name = 'cimnemom'")" = 1
  test "$login" = "$(content login-database keycloak)"
fi
# The old data is still available.
test "$(sql database cimnemom "SELECT count(*) FROM pg_database WHERE datname = 'cimnemom_before_restore'")" = 1
# A second restore replaces it. This is the backup from the time when the services operated.
docker compose run --rm restore "$backup" < /dev/null
sql database cimnemom "DROP TABLE public.backup_test"
docker compose up --detach --wait
if [ "$services" = "nmm store" ]; then
  # The backup contains the unsaved graph of a store that does not exist now. This is harmless until the store deletes it.
  test "$(unsaved)" = 1
  # The third statement came after the backup.
  test "$(count)" = 2
  insert 4
  test "$(count)" = 3
fi
echo "The backup and the restore operate correctly."
