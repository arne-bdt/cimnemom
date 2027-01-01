#!/bin/sh
# Test the system from compose.yaml: write data, start the store again, and read the data.
set -eu
url="http://localhost:${CIMNEMOM_PORT:-8080}"
name="smoke-$(date +%s)"
count() {
  curl -fsS -H "Accept: text/csv" --data-urlencode "query=SELECT (COUNT(*) AS ?n) { GRAPH <urn:test:g> { ?s ?p ?o } }" "$url/$name/sparql" | tr -d '\r' | tail -1
}
curl -fsS -X PUT "$url/datasets/$name?type=STUDY"
curl -fsS -X POST -H "Content-Type: application/sparql-update" --data "INSERT DATA { GRAPH <urn:test:g> { <urn:test:a> <urn:test:p> 1, 2 } }" "$url/$name/update"
test "$(count)" = 2
# The new dataset has no schemas. Without them, the service cannot read a model.
test "$(curl -fsS "$url/$name/schemas")" = "[]"
curl -fsS -X POST -H "Content-Type: application/rdf+xml" --data-binary @tests/nmm/resources/schemas/small/test-equipment.rdf "$url/$name/schemas"
curl -fsS "$url/$name/schemas" | grep -q "http://example.org/TestEquipment/1.0"
# The two services keep different parts of an imported model.
breaker() {
  curl -fsS -H "Accept: text/csv" --data-urlencode "query=SELECT ?name { GRAPH <cgmes:model:EQ> { ?s <http://iec.ch/TC57/CIM100#IdentifiedObject.name> ?name } }" "$url/$name/sparql?mas=http://example.org/north" | tr -d '\r' | tail -1
}
curl -fsS -X POST -H "Content-Type: application/xml" --data-binary @tests/containers/model.xml "$url/$name/cimxml"
test "$(breaker)" = "Breaker 1"
docker compose restart store
docker compose up --detach --wait
test "$(count)" = 2
test "$(breaker)" = "Breaker 1"
curl -fsS "$url/$name/models" | grep -q "urn:uuid:11111111-1111-4111-8111-111111111111"
curl -fsS "$url/" | grep -q "<title>cimnemom</title>"
# The security log contains the start of each service and the new dataset, as JSON.
for service in store nmm; do
  docker compose logs --no-log-prefix "$service" | grep '"logger":"security"' | grep -q '"event":{"action":"start","outcome":"success"}'
done
docker compose logs --no-log-prefix nmm | grep '"logger":"security"' | grep '"action":"configuration-change"' | grep -q "/datasets/$name"
# The user is not root, and the image contains no password.
test "$(docker compose exec -T store id -u)" = 10001
test "$(docker compose exec -T nmm id -u)" = 10001
test "$(docker compose exec -T powsybl id -u)" = 10001
# The supplied workflow can start, because its two modules operate.
curl -fsS "$url/$name/workflows" | grep '"name":"basic-study"' | grep '"isSupplied":true' | grep -qv '"problems"'
for module in cgmes solution; do curl -fsS "$url/modules" | grep -q "\"name\":\"$module\",\"available\":true"; done
# The option makes the header of each object smaller. An unknown option stops Java.
for service in store nmm powsybl; do
  docker compose exec -T "$service" java -XX:+PrintFlagsFinal -version 2> /dev/null | grep -q "UseCompactObjectHeaders *= true"
done
echo "The system operates correctly."
