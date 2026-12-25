# The common parts of backup.sh and restore.sh.
set -eu
umask 077
export PGOPTIONS="--client-min-messages=warning"
directory="${BACKUP_DIRECTORY:-/backups}"

fail() { echo "$1" >&2; exit 1; }

# The databases of this system: name, host and user. The login has its own database.
databases() {
  echo "cimnemom database cimnemom"
  if [ -n "${LOGIN_DATABASE_HOST:-}" ]; then echo "keycloak $LOGIN_DATABASE_HOST keycloak"; fi
}

# Use the connection of one database for the next PostgreSQL commands.
connect() {
  export PGHOST="$2" PGUSER="$3"
  if [ "$1" = keycloak ]; then PGPASSWORD="$(cat /run/secrets/login-database-password)"; else PGPASSWORD="$(cat /run/secrets/database-password)"; fi
  export PGPASSWORD
}
