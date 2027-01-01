#!/bin/sh
# Get the map of one area from OpenStreetMap data. The file replaces the old map only if the download is complete.
# The source of the data sees the area, but it sees no data of a grid.
# [impl->dsn~map-update~1]
set -eu
umask 022
area="${MAP_AREA:-}"
zoom="${MAP_ZOOM:-10}"
target="${MAP_DIRECTORY:-/map}/map.pmtiles"
builds="${MAP_BUILDS:-https://build.protomaps.com}"
list="${MAP_LIST:-https://build-metadata.protomaps.dev/builds.json}"

fail() { echo "$1 The old map did not change." >&2; exit 1; }
if ! echo "$area" | grep -Eq '^-?[0-9.]+,-?[0-9.]+,-?[0-9.]+,-?[0-9.]+$'; then
  fail "Set MAP_AREA to west,south,east,north in degrees, for example 2.5,49.4,6.4,51.6."
fi
echo "$zoom" | grep -Eq '^([0-9]|1[0-5])$' || fail "MAP_ZOOM must be a number from 0 to 15."

source="${MAP_SOURCE:-}"
if [ -z "$source" ]; then
  # The source keeps only the builds of the last days. Thus the name is not constant.
  build=$(wget -q -O - "$list" | tr ',{' '\n\n' | sed -n 's/.*"key" *: *"\([0-9]\{8\}\.pmtiles\)".*/\1/p' | sort | tail -n 1) || true
  [ -n "$build" ] || fail "The list of the builds is not available."
  source="$builds/$build"
fi

new="$target.new"
trap 'rm -f "$new"' EXIT INT TERM
rm -f "$new"
echo "Get the area $area up to zoom level $zoom from $source"
pmtiles extract "$source" "$new" "--bbox=$area" "--maxzoom=$zoom" || fail "The download failed."
pmtiles verify "$new" || fail "The new file is not correct."
mv -f "$new" "$target"
echo "The new map is ready: $(du -h "$target" | cut -f 1)."
