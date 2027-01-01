#!/bin/sh
# Make the users of the demo and load the sample data. A second start changes nothing.
# [impl->dsn~demo~6]
set -eu
keycloak="http://login:8080"
service="http://nmm:8080"
password="$(cat /run/secrets/login-admin-password)"
# The service accepts only its usual host names.
nmm() { curl -fsS -H "Authorization: Bearer $program" -H "Host: localhost" "$@"; }
token() { curl -fsS "$keycloak/realms/$1/protocol/openid-connect/token" --data-urlencode "$2=$password" -d "$3" | sed 's/.*"access_token":"\([^"]*\)".*/\1/'; }
admin() { curl -fsS -H "Authorization: Bearer $administrator" -H "Content-Type: application/json" "$@"; }
realm="$keycloak/admin/realms/cimnemom"
administrator="$(token master password 'grant_type=password&client_id=admin-cli&username=admin')"

give_role() { admin -o /dev/null "$realm/users/$1/role-mappings/realm" -d "[$(admin "$realm/roles/$2")]"; }
identifier() { sed 's/^\[*{"id":"\([^"]*\)".*/\1/'; }
# Make a user with one role.
user() {
  found="$(admin "$realm/users?exact=true&username=$1")"
  if [ "$found" = "[]" ]; then
    admin -o /dev/null "$realm/users" -d "{\"username\":\"$1\",\"firstName\":\"$2\",\"lastName\":\"$3\",\"email\":\"$1@example.org\",\"emailVerified\":true,\"enabled\":true,\"credentials\":[{\"type\":\"password\",\"value\":\"$password\",\"temporary\":false}]}"
    give_role "$(admin "$realm/users?exact=true&username=$1" | identifier)" "$4"
    echo "The user $1 has the role $4."
  fi
}
user uma Uma User model-user
user mona Mona Modeler modeler
user max Max Manager model-manager
user ada Ada Administrator model-administrator

# A program with a login of its own loads the data. It exists only during this time. The history shows its author as "Sample data".
remove_program() { for id in $(admin "$realm/clients?clientId=demo-data" | grep -o '^\[{"id":"[^"]*"' | cut -d '"' -f 4); do admin -X DELETE "$realm/clients/$id"; done; }
remove_program
trap remove_program EXIT
trap 'exit 1' INT TERM
admin -o /dev/null "$realm/clients" -d "{\"clientId\":\"demo-data\",\"secret\":\"$password\",\"publicClient\":false,\"standardFlowEnabled\":false,\"serviceAccountsEnabled\":true,\"defaultClientScopes\":[\"basic\",\"roles\"],
  \"protocolMappers\":[{\"name\":\"audience\",\"protocol\":\"openid-connect\",\"protocolMapper\":\"oidc-audience-mapper\",\"config\":{\"included.client.audience\":\"cimnemom\",\"access.token.claim\":\"true\"}},
    {\"name\":\"author\",\"protocol\":\"openid-connect\",\"protocolMapper\":\"oidc-hardcoded-claim-mapper\",\"config\":{\"claim.name\":\"preferred_username\",\"claim.value\":\"Sample data\",\"jsonType.label\":\"String\",\"access.token.claim\":\"true\"}}]}"
client="$(admin "$realm/clients?clientId=demo-data" | identifier)"
account="$(admin "$realm/clients/$client/service-account-user" | identifier)"
give_role "$account" model-manager
give_role "$account" model-administrator
program="$(token cimnemom client_secret 'grant_type=client_credentials&client_id=demo-data')"
master="$service/demo"
study="$service/demo-study"
contains() { case $1 in *"$2"*) ;; *) return 1 ;; esac; }
# Send a file to a dataset. The parameters are the method, the address, the type of the content, the message and the file.
load() { nmm -o /dev/null -X "$1" -H "Content-Type: $3" -H "SPARQL-VC-Message: $(echo "$4" | sed 's/ /%20/g')" --data-binary "@$5" "$2"; }

# The study with its data is the last step. After it, a start changes nothing, also if a user deleted a part of the data.
# Before it, each step looks for its result, and each import is complete or not visible. Thus an interrupted start continues.
# An answer goes into a variable first. Thus an error of the service stops this script, and does not look like absent data.
datasets="$(nmm "$service/datasets")"
hours=""
if contains "$datasets" '"demo-study"'; then hours="$(nmm "$study/models")"; fi
if ! contains "$hours" '"cgmes:model:SSH:'; then
  if ! contains "$datasets" '"demo"'; then nmm -o /dev/null -X PUT "$service/datasets/demo?type=MASTER_DATA"; fi
  models="$(nmm "$master/models")"
  if ! contains "$models" '"cgmes:model:EQ:svedala'; then
    echo "Load the master data."
    for file in /demo/schemas/*.rdf; do nmm -o /dev/null -H "Content-Type: application/rdf+xml" --data-binary "@$file" "$master/schemas"; done
    load PATCH "$master/profile-choices" application/json "Decide which profiles the master data contains" /demo/profile-choices.json
    load POST "$master/cimxml?kind=common" application/zip "Import the common data of both grids" /demo/common.zip
    # The rules are there before the grids. Thus the import starts their validation.
    load PUT "$master/data?branch=main&graph=cgmes:shapes:demo" text/turtle "Add the rules for the structure of a grid" /demo/rules.ttl
    load PUT "$master/data?branch=main&graph=cgmes:shapes:demo-power-flow" text/turtle "Add the rules for a power flow" /demo/power-flow-rules.ttl
    load PUT "$master/rule-sets" application/json "Add a quality gate for each type of dataset" /demo/rule-sets.json
    # The load, the generation and the results are not in the master data. These files of the archive are for the study.
    load POST "$master/cimxml?omit=only-in-studies" application/zip "Import the grids Svedala and Belgovia" /demo/grids.zip
  fi
  if ! contains "$models" '"cgmes:model:DL:svedala'; then load POST "$master/cimxml" application/zip "Import the diagrams of Svedala" /demo/diagrams.zip; fi
  . /demo/projects.sh
  echo "Make the study."
  if contains "$datasets" '"demo-study"'; then
    # An interrupted copy leaves a study without an origin and without data.
    origin="$(curl -sS -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $program" -H "Host: localhost" "$study/study")"
    if [ "$origin" = 404 ]; then nmm -o /dev/null -X DELETE "$service/datasets/demo-study"; datasets=""; fi
  fi
  if ! contains "$datasets" '"demo-study"'; then
    nmm -o /dev/null -H "Content-Type: application/json" "$master/studies" -d '{"name":"demo-study","start":"2022-06-16T22:00:00Z","end":"2022-06-17T22:00:00Z"}'
  fi
  # These files also contain the results of a power flow.
  load POST "$study/cimxml" application/zip "Import the data with times and the results" /demo/grids.zip
fi
remove_program
trap - EXIT
touch /tmp/ready
echo "The demo is ready: $CIMNEMOM_ADDRESS. The users are uma, mona, max and ada. The password is $password."
exec sleep infinity
