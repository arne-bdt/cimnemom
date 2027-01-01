#!/bin/sh
# Write the parts lists (SBOM, CycloneDX) into dist/sbom. Do "mvn package" and "docker compose build" first.
# [impl->dsn~parts-lists~2]
set -eu
cd "$(dirname "$0")/../.."
. src/security/tools.sh
out="$PWD/dist/sbom"
rm -rf "$out"
mkdir -p "$out"
# The Java programs contain their own lists.
for module in store nmm powsybl; do
  unzip -p "$(ls dist/$module/cimnemom-$module-*-app.jar)" META-INF/sbom/application.cdx.json > "$out/$module.cdx.json"
done
(cd src/ui && npm sbom --sbom-format cyclonedx --package-lock-only) > "$out/ui.cdx.json"
npm sbom --sbom-format cyclonedx --package-lock-only > "$out/book.cdx.json"
python3 src/security/julia.py "$out/sparlectra.cdx.json"
# The images also contain an operating system and a Java or Julia runtime.
for image in store nmm powsybl sparlectra cgmes solution; do
  if docker image inspect "cimnemom-$image" > /dev/null 2>&1; then
    "$(syft)" scan "docker:cimnemom-$image" --quiet --output "cyclonedx-json=$out/image-$image.cdx.json"
  elif [ "${1:-}" = --without-images ]; then
    echo "There is no list for the image cimnemom-$image."
  else
    echo "The image cimnemom-$image does not exist. Build it, or use --without-images." >&2
    exit 1
  fi
done
ls -1 "$out"
