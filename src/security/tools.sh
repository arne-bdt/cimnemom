# Get two programs with a fixed version. The checksums are here, thus a changed download cannot start.
# To update them, compare the checksums with the signed release first.
cache="$PWD/tools/.cache"

download() {
  if [ "$(uname -sm)" != "Linux x86_64" ]; then echo "These tools operate only on Linux with x86-64." >&2; exit 1; fi
  if ! echo "$3  $1" | sha256sum -c --status > /dev/null 2>&1; then
    mkdir -p "$cache"
    curl -fsSL --retry 3 -o "$1.new" "$2"
    echo "$3  $1.new" | sha256sum -c --status > /dev/null 2>&1 || { rm -f "$1.new"; echo "The checksum of $2 is not correct." >&2; exit 1; }
    mv "$1.new" "$1"
  fi
}

osv_scanner() {
  download "$cache/osv-scanner-2.8.1" https://github.com/google/osv-scanner/releases/download/v2.8.1/osv-scanner_linux_amd64 \
    57f5f728d1d2e5fe74c38e9e900d3ce707316b206360cfc3a798eb997d183b1f
  chmod +x "$cache/osv-scanner-2.8.1"
  echo "$cache/osv-scanner-2.8.1"
}

syft() {
  download "$cache/syft-1.58.0.tar.gz" https://github.com/anchore/syft/releases/download/v1.58.0/syft_1.58.0_linux_amd64.tar.gz \
    8bf6b1b9f1cd0b9eaca595f8f4b45f5d2815850a5b0f78d31fac0023772d24e8
  tar -xzf "$cache/syft-1.58.0.tar.gz" -C "$cache" syft
  echo "$cache/syft"
}
