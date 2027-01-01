#!/bin/sh
# Calculate the power flow of the two grids of the demo in the system from compose.yaml. The system must have no login.
set -eu
url="http://localhost:${CIMNEMOM_PORT:-8080}"
name="power-flow-$(date +%s)"
send() { curl -fsS -o /dev/null -H "Content-Type: $1" --data-binary "@$2" "$url/$name/$3"; }
member() { sed -n "s/.*\"$1\":\"\([^\"]*\)\".*/\1/p"; }
curl -fsS "$url/modules" | grep -q '"name":"powsybl","available":true' || { echo "The PowSyBl module does not answer."; exit 1; }
curl -fsS -X PUT "$url/datasets/$name?type=STUDY"
for schema in tests/nmm/resources/schemas/cgmes-3.0*/*.rdf; do send application/rdf+xml "$schema" schemas; done
send application/zip src/demo/common.zip "cimxml?kind=common"
send application/zip src/demo/grids.zip cimxml
start() { curl -fsS -D - -o /dev/null -H "Content-Type: application/json" --data "{\"module\":\"powsybl\",\"function\":\"${2:-POWER_FLOW}\",\"authority\":\"http://svedala.sd/CGMES\",\"parameters\":{$1}}" "$url/$name/calculations" | tr -d '\r' | sed -n 's/^[Ll]ocation: //p'; }
# Wait for the end of one calculation. Its last status is then in the variables.
wait_for() {
  change=-1
  for _ in $(seq 60); do
    answer=$(curl -fsS "$url$1?after=$change")
    state=$(echo "$answer" | grep -o '"status":"[A-Z]*","change":[0-9]*')
    status=$(echo "$state" | member status)
    change=${state##*:}
    case $status in DONE | FAILED) break ;; esac
  done
  test "$status" = DONE || { echo "$answer"; exit 1; }
}
# A module reaches only the NMM service. The addresses test the network, and not only the names.
# [utest->dsn~module-network~1]
from_module() { docker compose exec -T powsybl wget -q -T 3 -O /dev/null "$1" 2> /dev/null; }
from_module http://nmm:8080/actuator/health/readiness || { echo "The module does not reach the NMM service."; exit 1; }
for target in store:8081 database:5432; do
  for host in "${target%:*}" $(docker compose exec -T "${target%:*}" hostname -i); do
    if docker compose exec -T powsybl nc -z -w 3 "$host" "${target#*:}" 2> /dev/null; then echo "The module reaches $target at $host."; exit 1; fi
  done
done
# The store has all permissions for a request without a user. Thus it needs the key.
docker compose exec -T nmm wget -S -T 3 -O /dev/null http://store:8081/datasets 2>&1 | grep -q " 401 " || { echo "The store does not need a key."; exit 1; }
wait_for "$(start "")"
# The result is only in the branch of the calculation.
branch=$(echo "$answer" | grep -o '"branch":"temporary-[^"]*"' | member branch)
voltages() { curl -fsS -H "Accept: text/csv" --data-urlencode "query=SELECT (COUNT(*) AS ?n) { GRAPH <cgmes:model:SV> { ?s <http://iec.ch/TC57/CIM100#SvVoltage.v> ?v } }" "$url/$name/sparql?branch=$1&mas=http://svedala.sd/CGMES" | tr -d '\r' | tail -1; }
test "$(voltages "$branch")" -gt 0
# The matrix library is native code. Without correct locks, many calculations at the same time stop the module.
addresses=$(for _ in $(seq 24); do start '"voltageInitMode":"DC_VALUES"'; done; for function in CAPACITY OUTAGES OUTAGES OUTAGES; do start "" "$function"; done)
for address in $addresses; do
  wait_for "$address"
  curl -fsS -X DELETE "$url$address"
done
# The last calculation examined outages.
echo "$answer" | grep -q '"name":"Examined outages","value":"[1-9]' || { echo "$answer"; exit 1; }
echo "The power flow operates correctly. The result contains $(voltages "$branch") voltages, and the branch main contains $(voltages main)."
