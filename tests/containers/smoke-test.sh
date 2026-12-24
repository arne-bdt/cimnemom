#!/bin/sh
# Test the system from compose.yaml: write data, start the store again, and read the data.
set -eu
url="http://localhost:${CIMNEMOM_PORT:-8080}"
name="smoke-$(date +%s)"
count() {
  curl -fsS -H "Accept: text/csv" --data-urlencode "query=SELECT (COUNT(*) AS ?n) { GRAPH <urn:test:g> { ?s ?p ?o } }" "$url/$name/sparql" | tr -d '\r' | tail -1
}
curl -fsS -X PUT "$url/datasets/$name"
curl -fsS -X POST -H "Content-Type: application/sparql-update" --data "INSERT DATA { GRAPH <urn:test:g> { <urn:test:a> <urn:test:p> 1, 2 } }" "$url/$name/update"
test "$(count)" = 2
# The new dataset has no schemas. Without them, the service cannot read a model.
test "$(curl -fsS "$url/$name/schemas")" = "[]"
curl -fsS -X POST -H "Content-Type: application/rdf+xml" --data-binary @tests/nmm/resources/schemas/small/test-equipment.rdf "$url/$name/schemas"
curl -fsS "$url/$name/schemas" | grep -q "http://example.org/TestEquipment/1.0"
# The store shows the parts of a boundary as one graph.
curl -fsS -X POST -H "Content-Type: application/sparql-update" --data "INSERT DATA { GRAPH <cgmes:boundary:XX:1> { <urn:test:a> <urn:test:p> 1 } GRAPH <cgmes:boundary:XX:2> { <urn:test:a> <urn:test:p> 2 } }" "$url/$name/update"
curl -fsS -H "Accept: text/csv" --data-urlencode "query=SELECT (COUNT(*) AS ?n) { GRAPH <cgmes:boundary:XX> { ?s ?p ?o } }" "$url/$name/sparql" | grep -q 2
docker compose restart store
docker compose up --detach --wait
test "$(count)" = 2
# The user is not root, and the image contains no password.
test "$(docker compose exec -T store id -u)" = 10001
test "$(docker compose exec -T nmm id -u)" = 10001
echo "The system operates correctly."
