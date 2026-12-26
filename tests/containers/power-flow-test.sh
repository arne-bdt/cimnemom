#!/bin/sh
# Calculate the power flow of the two grids of the demo in the system from compose.yaml. The system must have no login.
set -eu
url="http://localhost:${CIMNEMOM_PORT:-8080}"
name="power-flow-$(date +%s)"
send() { curl -fsS -o /dev/null -H "Content-Type: $1" --data-binary "@$2" "$url/$name/$3"; }
member() { sed -n "s/.*\"$1\":\"\([^\"]*\)\".*/\1/p"; }
curl -fsS "$url/modules" | grep -q '"name":"powsybl","available":true' || { echo "The PowSyBl module does not answer."; exit 1; }
curl -fsS -X PUT "$url/datasets/$name"
for schema in tests/nmm/resources/schemas/cgmes-3.0/*.rdf; do send application/rdf+xml "$schema" schemas; done
send application/zip src/demo/common.zip "cimxml?kind=common"
send application/zip src/demo/grids.zip cimxml
# The page of the calculation gives the identifier.
address=$(curl -fsS -D - -o /dev/null -H "Content-Type: application/json" --data '{"module":"powsybl","authority":"http://svedala.sd/CGMES","parameters":{}}' "$url/$name/calculations" | tr -d '\r' | sed -n 's/^[Ll]ocation: //p')
status=WAITING
for _ in $(seq 60); do
  answer=$(curl -fsS "$url$address?after=$status")
  status=$(echo "$answer" | sed 's/.*"message":"[^"]*",//' | member status)
  case $status in DONE | FAILED) break ;; esac
done
test "$status" = DONE || { echo "$answer"; exit 1; }
# The result is only in the branch of the calculation.
branch=$(echo "$answer" | grep -o '"branch":"temporary-[^"]*"' | member branch)
voltages() { curl -fsS -H "Accept: text/csv" --data-urlencode "query=SELECT (COUNT(*) AS ?n) { GRAPH <cgmes:model:SV> { ?s <http://iec.ch/TC57/CIM100#SvVoltage.v> ?v } }" "$url/$name/sparql?branch=$1&mas=http://svedala.sd/CGMES" | tr -d '\r' | tail -1; }
test "$(voltages "$branch")" -gt 0
echo "The power flow operates correctly. The result contains $(voltages "$branch") voltages, and the branch main contains $(voltages main)."
