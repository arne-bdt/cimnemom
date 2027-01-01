#!/bin/sh
# Compare the parts lists with the database of known vulnerabilities at https://osv.dev. This sends the names and versions of the parts.
# The file src/security/vulnerabilities.toml contains the accepted exceptions.
# [impl->dsn~vulnerability-check~2]
set -eu
cd "$(dirname "$0")/../.."
. src/security/tools.sh
scanner="$(osv_scanner)"
# A scanner that finds nothing is possibly defective. Thus it must first find a famous vulnerability.
bad="$PWD/dist/known-vulnerability.cdx.json"
printf '{"bomFormat":"CycloneDX","specVersion":"1.5","version":1,"components":[{"type":"library","group":"org.apache.logging.log4j","name":"log4j-core","version":"2.14.1","purl":"pkg:maven/org.apache.logging.log4j/log4j-core@2.14.1"}]}' > "$bad"
result=0
found="$("$scanner" scan source -L "$bad" 2> /dev/null)" || result=$?
rm -f "$bad"
if [ "$result" != 1 ] || ! echo "$found" | grep -q "GHSA-jfh8-c2jp-5v3q"; then
  echo "The scanner does not operate correctly. It did not find a known vulnerability." >&2
  exit 1
fi
set --
for list in dist/sbom/*.cdx.json; do
  [ -s "$list" ] || { echo "There are no parts lists. Start src/security/sbom.sh first." >&2; exit 1; }
  set -- "$@" -L "$PWD/$list"
done
"$scanner" scan source --config "$PWD/src/security/vulnerabilities.toml" "$@"
# The scanner does not know Julia.
python3 src/security/julia.py --check

# The project cannot correct the images of others. Thus this part shows a warning and does not fail, except if the scanner fails.
[ "${IMAGES_OF_OTHERS:-}" = yes ] || exit 0
sed -n 's/^ *image: *\([^ ]*[:/][^ ]*\)$/\1/p' compose*.yaml | sort -u | while read -r image; do
  docker pull --quiet "$image" > /dev/null
  result=0
  "$scanner" scan image "$image" > dist/image-scan.txt 2> /dev/null || result=$?
  if [ "$result" -gt 1 ]; then echo "The scanner failed for $image." >&2; exit 1; fi
  sed -n '/^Container Scanning Result/,/^For the most/p' dist/image-scan.txt
  if [ "$result" = 1 ]; then
    echo "::warning title=$image::$(grep '^Total' dist/image-scan.txt) $(grep 'can be fixed' dist/image-scan.txt || true)"
  fi
done
