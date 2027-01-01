#!/bin/sh
# Write the parts lists (SBOM, CycloneDX) into dist/sbom. Do "mvn package" first, with a connection to the internet: Maven writes no list without it.
set -eu
cd "$(dirname "$0")/../.."
out="$PWD/dist/sbom"
rm -rf "$out"
mkdir -p "$out"
# Each Java program contains its own list. To delete a component needs no change here.
for program in components/*/target/*-app.jar; do
  [ -e "$program" ] || continue
  name="$(basename "$program" -app.jar)"
  unzip -p "$program" META-INF/sbom/application.cdx.json > "$out/$name.cdx.json" || { echo "$program contains no parts list." >&2; exit 1; }
done
npm sbom --sbom-format cyclonedx --package-lock-only > "$out/book.cdx.json"
ls -1 "$out"
