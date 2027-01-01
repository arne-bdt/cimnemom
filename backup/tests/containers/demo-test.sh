#!/bin/sh
# Test the demo: the users, their roles, the master data, the study, and a second start. It must operate at the usual ports.
# The test makes a study and deletes a project. Thus it needs a demo that nobody used before.
# [utest->dsn~demo~6]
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
# Read as a model user
get() { curl -fsS -b "$work/uma" "$app$1"; }
models() { get "/$1/models" | grep -o '"data":"cgmes:[^"]*"' | sort -u; }
# [utest->dsn~dataset-types~4]
for dataset in demo:MASTER_DATA demo-study:STUDY; do get "/session?dataset=${dataset%:*}" | grep -q "\"type\":\"${dataset#*:}\"" || fail "The dataset ${dataset%:*} does not have the type ${dataset#*:}."; done
for dataset in demo demo-study; do
  schemas=$(get "/$dataset/schemas")
  for name in DL DY EQ EQBD FH GL OP SC SSH SV TP; do echo "$schemas" | grep -q "\"name\":\"$name\"" || fail "The dataset $dataset does not contain the schema $name."; done
  for name in common:EQ boundary:EQ model:EQ:svedala model:EQ:belgovia model:DL:svedala; do models $dataset | grep -q "cgmes:$name" || fail "The dataset $dataset does not contain $name."; done
  if get "/$dataset/models" | grep -q '"missing":\["'; then fail "The data in $dataset refers to unknown models."; fi
done
# The master data has no times, and it does not contain SSH, TP and SV.
if models demo | grep -E 'model:(SSH|TP|SV)|:[0-9]{8}T'; then fail "The master data contains data with a time."; fi
for name in SSH TP SV; do for grid in svedala belgovia; do models demo-study | grep -q "cgmes:model:$name:$grid.*:20220616T233000Z" || fail "The study does not contain $name of $grid."; done; done
get /demo-study/study | grep -q '"source":"demo"' || fail "The study does not come from the master data."
get /demo-study/study/missing | grep -q '"isComplete":true' || fail "The study is not ready for a calculation."
[ "$(get /demo/projects | grep -o '"branch":"[a-z0-9-]*"' | sort -u | wc -l)" = 3 ] || fail "The master data does not contain the three projects."
# Each dataset has its own quality gate. The validations operate in the background.
gate() {
  for _ in $(seq 60); do
    gates=$(get "/$1/gates")
    case $gates in *'"RUNNING"'* | *'"NOT_EXAMINED"'*) sleep 1 ;; *) break ;; esac
  done
  case $gates in *"\"name\":\"$2\""*"\"status\":\"${4:-PASSED}\""*) ;; *) fail "The gate $2 of $1 is not ${4:-PASSED}: $gates" ;; esac
  case $gates in *"\"name\":\"$3\""*) fail "The gate $3 applies to $1." ;; esac
}
gate demo structure power-flow
gate demo-study power-flow structure
# The supplied results are complete: the context contains them together with their inputs.
get "/demo-study/context?mas=http://svedala.sd/CGMES" | grep -q '"data":"cgmes:model:SV:svedala' || fail "The study has no valid result of a power flow."
# A modeler can calculate a power flow. The module has only a key for this calculation. The parameters are the dataset and the number of violated limits.
send() { curl -fsS -b "$work/mona" -H "Origin: $app" "$@"; }
parameters='{"module":"powsybl","authority":"http://svedala.sd/CGMES","parameters":{}}'
power_flow() {
  address=$(send -D - -o /dev/null -H "Content-Type: application/json" --data "$parameters" "$app/$1/calculations" | tr -d '\r' | sed -n 's/^[Ll]ocation: //p')
  for _ in $(seq 60); do
    answer=$(send "$app$address")
    case $answer in *'"status":"DONE"'* | *'"status":"FAILED"'*) break ;; esac
    sleep 1
  done
  case $answer in *'"status":"DONE"'*"{\"name\":\"Violated limits\",\"value\":\"$2\""*) ;; *) fail "The calculation in $1 does not have $2 violated limits: $answer" ;; esac
}
power_flow demo-study 1
# The project with the second transformer solves the problem. The new objects have no values for a time yet.
send -o /dev/null -H "Content-Type: application/json" --data '{"name":"demo-project","start":"2022-06-16T22:00:00Z","end":"2022-06-17T22:00:00Z","timedData":{"study":"demo-study"}}' "$app/demo/studies?branch=second-transformer" || fail "There is no study of the project."
get /demo-project/study/missing | grep -q '"isComplete":false' || fail "The study of the project does not name the objects without values."
# The gate finds these objects too, although no file with times names them.
for mas in http://svedala.sd/CGMES http://belgovia.bo/CGMES; do send -o /dev/null -X POST "$app/demo-project/validations?rules=power-flow&mas=$mas&scenarioTime=2022-06-16T23:30:00Z" || fail "The validation of $mas does not start."; done
gate demo-project power-flow structure NOT_PASSED
power_flow demo-project 0
# A power flow is possible only in a study.
[ "$(curl -sS -o /dev/null -w '%{http_code}' -b "$work/mona" -H "Origin: $app" -H "Content-Type: application/json" --data "$parameters" "$app/demo/calculations")" = 400 ] || fail "The master data permits a power flow."
# After the first start, a user can delete a project, and it does not come back.
project=$(get "/demo/projects?branch=new-name" | grep -o '"id":"*[0-9a-f-]*' | head -1 | sed 's/.*[:"]//')
send -o /dev/null -X DELETE "$app/demo/projects/$project" || fail "The project was not deleted."
state() { for dataset in demo demo-study; do get "/$dataset/version/branches/main"; get "/$dataset/version/branches"; done; get /datasets; get /demo/projects | grep -o '"branch":"[a-z0-9-]*"' | sort; }
before=$(state)
demo restart demo
demo up --detach --wait
[ "$before" = "$(state)" ] || fail "The second start changed the data."
# Only this computer can connect, because everybody knows the passwords.
demo ps --format '{{.Ports}}' | grep -- '->' | tr ',' '\n' | grep -- '->' | grep -v '^ *127\.0\.0\.1:' && fail "A port is open for the network."
# The program with all rights does not exist any more.
token=$(curl -fsS -d "grant_type=password&client_id=admin-cli&username=admin&password=cimnemom-demo" "http://localhost:${CIMNEMOM_LOGIN_PORT:-8180}/realms/master/protocol/openid-connect/token" | sed 's/.*"access_token":"\([^"]*\)".*/\1/')
[ "$(curl -fsS -H "Authorization: Bearer $token" "http://localhost:${CIMNEMOM_LOGIN_PORT:-8180}/admin/realms/cimnemom/clients?clientId=demo-data")" = "[]" ] || fail "The program for the data still exists."
echo "The demo operates correctly."
