#!/bin/sh
# Test the demo: the users, their roles, the data, and a second start. It must operate at the usual ports.
# [utest->dsn~demo~4]
set -eu
app="http://localhost:${CIMNEMOM_PORT:-8080}"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
fail() { echo "$1"; exit 1; }
demo() { docker compose -f compose.demo.yaml "$@"; }
# Log in as a browser does.
login() {
  form=$(curl -fsSL -b "$work/$1" -c "$work/$1" -H "Accept: text/html" "$app/" | sed -n 's/.*action="\([^"]*\)".*/\1/p' | head -1 | sed 's/&amp;/\&/g')
  curl -fsSL -o /dev/null -b "$work/$1" -c "$work/$1" --data-urlencode "username=$1" --data-urlencode "password=cimnemom-demo" "$form" || fail "The login of $1 failed."
  curl -fsS -b "$work/$1" "$app/session" | grep -q "\"roles\":\[\"$2\"\]" || fail "The user $1 does not have the role $2."
}
login uma model-user
login mona modeler
login max model-manager
login ada model-administrator
schemas=$(curl -fsS -b "$work/uma" "$app/demo/schemas")
for name in DL DY EQ EQBD FH GL OP SC SSH SV TP; do echo "$schemas" | grep -q "\"name\":\"$name\"" || fail "The dataset does not contain the schema $name."; done
models() { curl -fsS -b "$work/uma" "$app/demo/models" | grep -o '"data":"cgmes:[^"]*:2022[^"]*"' | sort -u; }
for name in common:EQ boundary:EQ model:EQ:svedala model:SSH:svedala model:SV:belgovia model:DL:svedala; do models | grep -q "cgmes:$name" || fail "The data does not contain $name."; done
if curl -fsS -b "$work/uma" "$app/demo/models" | grep -q '"missing":\["'; then fail "The data refers to unknown models."; fi
curl -fsS -b "$work/uma" "$app/demo/profiles" | grep -q '"cgmes:shapes:demo"' || fail "The dataset does not contain the rules."
[ "$(curl -fsS -b "$work/uma" "$app/demo/projects" | grep -o '"branch":"[a-z0-9-]*"' | sort -u | wc -l)" = 3 ] || fail "The dataset does not contain the three projects."
# A modeler can calculate a power flow. The module has only a key for this calculation.
calculation() { curl -fsS -b "$work/mona" "$@"; }
address=$(calculation -D - -o /dev/null -H "Origin: $app" -H "Content-Type: application/json" --data '{"module":"powsybl","authority":"http://svedala.sd/CGMES","parameters":{}}' "$app/demo/calculations" | tr -d '\r' | sed -n 's/^[Ll]ocation: //p')
for _ in $(seq 60); do
  answer=$(calculation "$app$address")
  case $answer in *'"status":"DONE"'* | *'"status":"FAILED"'*) break ;; esac
  sleep 1
done
case $answer in *'"status":"DONE"'*) ;; *) fail "The calculation has no result: $answer" ;; esac
version() { curl -fsS -b "$work/uma" "$app/demo/version/branches/main"; }
before=$(version)
demo restart demo
demo up --detach --wait
[ "$before" = "$(version)" ] || fail "The second start changed the data."
# Only this computer can connect, because everybody knows the passwords.
demo ps --format '{{.Ports}}' | grep -- '->' | tr ',' '\n' | grep -- '->' | grep -v '^ *127\.0\.0\.1:' && fail "A port is open for the network."
# The program with all rights does not exist any more.
token=$(curl -fsS -d "grant_type=password&client_id=admin-cli&username=admin&password=cimnemom-demo" "http://localhost:${CIMNEMOM_LOGIN_PORT:-8180}/realms/master/protocol/openid-connect/token" | sed 's/.*"access_token":"\([^"]*\)".*/\1/')
[ "$(curl -fsS -H "Authorization: Bearer $token" "http://localhost:${CIMNEMOM_LOGIN_PORT:-8180}/admin/realms/cimnemom/clients?clientId=demo-data")" = "[]" ] || fail "The program for the data still exists."
echo "The demo operates correctly."
