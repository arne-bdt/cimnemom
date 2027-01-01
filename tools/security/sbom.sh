#!/bin/sh
# Write the parts lists (SBOM, CycloneDX) into dist/sbom. Do "mvn package" first, with a connection to the internet: Maven writes no list without it.
set -eu
cd "$(dirname "$0")/../.."
out="$PWD/dist/sbom"
rm -rf "$out"
mkdir -p "$out"
# Each Java program contains its own list. To delete a component needs no change here.
for program in core/server/target/*-app.jar components/*/target/*-app.jar; do
  [ -e "$program" ] || continue
  name="$(basename "$program" -app.jar)"
  unzip -p "$program" META-INF/sbom/application.cdx.json > "$out/$name.cdx.json" || { echo "$program contains no parts list." >&2; exit 1; }
done
# The book and each web interface have their own libraries.
for lock in book/package-lock.json core/ui/package-lock.json components/*/ui/package-lock.json; do
  [ -e "$lock" ] || continue
  folder="$(dirname "$lock")"
  (cd "$folder" && npm sbom --sbom-format cyclonedx --package-lock-only) > "$out/$(echo "$folder" | tr / -).cdx.json"
done
ls -1 "$out"
