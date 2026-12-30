#!/bin/sh
# Test the encrypted access: the certificates, the closed paths and a complete login. COMPOSE_FILE must contain the three files.
# [utest->dsn~tls-proxy~2]
set -eu
port="${CIMNEMOM_TLS_PORT:-443}"
suffix="${CIMNEMOM_TLS_SUFFIX:-}"
app="https://${CIMNEMOM_HOST:-cimnemom.localhost}$suffix"
login="https://${CIMNEMOM_LOGIN_HOST:-login.localhost}$suffix"
local="http://localhost:${CIMNEMOM_LOGIN_PORT:-8180}"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
fail() { echo "$1"; exit 1; }
equal() { [ "$2" = "$3" ] || fail "$1: expected $2, but it was $3"; }
docker compose cp proxy:/data/caddy/pki/authorities/local/root.crt "$work/root.crt" > /dev/null
get() { curl -sS --cacert "$work/root.crt" --connect-to "::127.0.0.1:$port" "$@"; }
status() { get -o /dev/null -w '%{http_code}' "$@"; }

# Only the proxy is open. The service has no port of its own.
test -z "$(docker compose port nmm 8080 2> /dev/null | grep -v ':0$' || true)" || fail "The port of the service is open."
equal "Data without a login" 401 "$(status "$app/datasets")"
equal "Measurements" 404 "$(status "$app/actuator/prometheus")"
equal "Health" 404 "$(status "$app/actuator")"
for path in /admin /admin/ /admin/master/console/ /metrics /health /realms/master /realms/master/protocol/openid-connect/token /realms/Master/account "/realms/master;a=b/account" /realms//master/account \
  /realms/%6Daster/account /realms/cimnemom/../master/account "/realms/cimnemom/..;/master/account" /realms/cimnemom/..%2Fmaster/account "/realms/cimnemom/%2e%2e;/master/account" "/resources/..;/realms/master/account"; do equal "$path" 404 "$(status --path-as-is "$login$path")"; done
for path in /realms/cimnemom/.well-known/openid-configuration /realms/cimnemom/account/; do equal "$path" 200 "$(status "$login$path")"; done
equal "A different host name" "" "$(get "https://other.localhost$suffix/" 2> /dev/null || true)"
if curl -s -o /dev/null --max-time 5 --cacert "$work/root.crt" --tls-max 1.1 --connect-to "::127.0.0.1:$port" "$app/"; then fail "The proxy accepts an old version of TLS."; fi
if curl -s -o /dev/null --max-time 5 --connect-to "::127.0.0.1:$port" "$app/"; then fail "The certificate is not from the own authority."; fi
get -o /dev/null -D "$work/headers" "$app/datasets"
grep -qi '^strict-transport-security:' "$work/headers" || fail "The header for TLS is missing."
if grep -qi '^server:\|^via:' "$work/headers"; then fail "The answer contains the name of the program."; fi

# The administrator uses the port that only this computer can reach.
password="only-for-this-test-$(date +%s)"
token=$(curl -fsS --data-urlencode "password=$(cat secrets/login-admin-password)" -d "grant_type=password&client_id=admin-cli&username=admin" \
  "$local/realms/master/protocol/openid-connect/token" | sed 's/.*"access_token":"\([^"]*\)".*/\1/')
user="tls-$(date +%s)"
curl -fsS -o /dev/null -H "Authorization: Bearer $token" -H "Content-Type: application/json" "$local/admin/realms/cimnemom/users" \
  -d "{\"username\":\"$user\",\"enabled\":true,\"email\":\"$user@example.org\",\"firstName\":\"T\",\"lastName\":\"T\",\"emailVerified\":true,\"credentials\":[{\"type\":\"password\",\"value\":\"$password\",\"temporary\":false}]}"

# The login of a browser: page, form, and back to the page.
browser() { get -L -b "$work/cookies" -c "$work/cookies" "$@"; }
browser -H "Accept: text/html" "$app/" > "$work/form"
action=$(sed -n 's/.*action="\([^"]*\)".*/\1/p' "$work/form" | head -1 | sed 's/&amp;/\&/g')
case "$action" in "$login"/*) ;; *) fail "The login form has a different address: $action" ;; esac
browser --data-urlencode "username=$user" --data-urlencode "password=$password" "$action" | grep -q "<title>cimnemom</title>" || fail "The login failed."
browser "$app/session" | grep -q "$user" || fail "There is no session."
awk '$6 == "JSESSIONID" && $4 != "TRUE" { exit 1 }' "$work/cookies" || fail "The cookie is not only for TLS."
docker compose logs --no-log-prefix nmm | grep '"action":"login"' | grep -q '"outcome":"success"' || fail "The security log does not contain the login."
echo "The encrypted access operates correctly."
