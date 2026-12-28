#!/bin/sh
# Make the users of the demo and load the sample data. A second start changes nothing.
# [impl->dsn~demo~4]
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
# The grids are the last step, and each import is complete or not visible. Thus an interrupted start continues.
if ! nmm "$service/datasets" | grep -q '"demo"'; then nmm -o /dev/null -X PUT "$service/datasets/demo"; fi
if ! nmm "$service/demo/models" | grep -q '"cgmes:model:EQ:svedala'; then
  echo "Load the sample data."
  for file in /demo/schemas/*.rdf; do nmm -o /dev/null -H "Content-Type: application/rdf+xml" --data-binary "@$file" "$service/demo/schemas"; done
  nmm -o /dev/null -H "Content-Type: application/zip" -H "SPARQL-VC-Message: Import%20the%20common%20data%20of%20both%20grids" --data-binary @/demo/common.zip "$service/demo/cimxml?kind=common"
  nmm -o /dev/null -H "Content-Type: application/zip" -H "SPARQL-VC-Message: Import%20the%20grids%20Svedala%20and%20Belgovia" --data-binary @/demo/grids.zip "$service/demo/cimxml"
fi
if ! nmm "$service/demo/models" | grep -q '"cgmes:model:DL:svedala'; then
  nmm -o /dev/null -H "Content-Type: application/zip" -H "SPARQL-VC-Message: Import%20the%20diagrams%20of%20Svedala" --data-binary @/demo/diagrams.zip "$service/demo/cimxml"
fi
# The projects are only for a new demo. A user can delete them.
projects="$(nmm "$service/demo/projects")"
if [ "$projects" = "[]" ] && ! nmm "$service/demo/version/branches" | grep -q '"wind-park"'; then . /demo/projects.sh; fi
# If the rules exist, the user can already have different ones.
if ! nmm "$service/demo/profiles" | grep -q '"cgmes:shapes:'; then
  nmm -o /dev/null -X PUT -H "Content-Type: text/turtle" -H "SPARQL-VC-Message: Add%20the%20rules%20of%20the%20demo" --data-binary @/demo/rules.ttl "$service/demo/data?branch=main&graph=cgmes:shapes:demo"
fi
remove_program
trap - EXIT
touch /tmp/ready
echo "The demo is ready: $CIMNEMOM_ADDRESS. The users are uma, mona, max and ada. The password is $password."
exec sleep infinity
