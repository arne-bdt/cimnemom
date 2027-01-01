#!/bin/sh
# Compare the parts lists with the database of known vulnerabilities at https://osv.dev. This sends the names and versions of the parts.
# The file vulnerabilities.toml contains the accepted exceptions.
set -eu
cd "$(dirname "$0")/../.."
if [ "$(uname -sm)" != "Linux x86_64" ]; then echo "The scanner operates only on Linux with x86-64." >&2; exit 1; fi
# A fixed version with its checksum, thus a changed download cannot start. To update it, compare the checksum with the signed release first.
scanner="$PWD/tools/.cache/osv-scanner-2.8.1"
checksum=57f5f728d1d2e5fe74c38e9e900d3ce707316b206360cfc3a798eb997d183b1f
if ! echo "$checksum  $scanner" | sha256sum -c --status > /dev/null 2>&1; then
  mkdir -p tools/.cache
  curl -fsSL --retry 3 -o "$scanner.new" https://github.com/google/osv-scanner/releases/download/v2.8.1/osv-scanner_linux_amd64
  echo "$checksum  $scanner.new" | sha256sum -c --status > /dev/null 2>&1 || { rm -f "$scanner.new"; echo "The checksum of the scanner is not correct." >&2; exit 1; }
  mv "$scanner.new" "$scanner"
fi
chmod +x "$scanner"
# A scanner that finds nothing is possibly defective. Thus it must first find a famous vulnerability.
mkdir -p dist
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
  [ -s "$list" ] || { echo "There are no parts lists. Start tools/security/sbom.sh first." >&2; exit 1; }
  set -- "$@" -L "$PWD/$list"
done
"$scanner" scan source --config "$PWD/tools/security/vulnerabilities.toml" "$@"
