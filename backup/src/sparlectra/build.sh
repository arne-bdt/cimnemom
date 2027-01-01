#!/bin/sh
# Only for the build of the image: "libraries" installs Julia and compiles the libraries, and "program" compiles the module.
# Without this, the first calculation must wait for the compiler.
# [impl->dsn~sparlectra-start~1]
set -eu
# The compiled form must operate on all processors, not only on the one of this computer. A second form is for processors with AVX2.
case $(uname -m) in
  x86_64) export JULIA_CPU_TARGET="generic;haswell,-rdrnd" ;;
  *) export JULIA_CPU_TARGET=generic ;;
esac
export JULIA_PKG_PRECOMPILE_AUTO=0

if [ "$1" = program ]; then
  # "using" compiles also the package manager, which the image does not contain.
  julia --startup-file=no --project=/app --threads=2,1 -e 'Base.compilecache(Base.identify_package("CimnemomSparlectra"))'
  exit
fi
mkdir -p /opt/julia /licenses /app/src
tar -xzf /julia/julia.tar.gz -C /opt/julia --strip-components=1
echo "module CimnemomSparlectra end" > /app/src/CimnemomSparlectra.jl
julia --startup-file=no --project=/app -e 'using Pkg; Pkg.instantiate(); Pkg.precompile(collect(keys(Pkg.project().dependencies)))'
for file in /opt/depot/packages/*/*/LICENSE*; do
  name=${file#/opt/depot/packages/}
  cp "$file" "/licenses/${name%%/*}.txt"
done
cp /opt/julia/LICENSE.md /licenses/julia.txt
# These parts are only for the build and for the work at a terminal. The file src/security/julia.py also names those with known vulnerabilities.
rm -rf /app/src
cd /opt/depot && rm -rf registries logs clones packages/*/*/.github packages/*/*/docs packages/*/*/test
# Sparlectra also contains two packages with the license AGPL. The module does not use them, and the image must not contain them.
rm -rf packages/Sparlectra/*/lib
if grep -rl "GNU AFFERO GENERAL PUBLIC LICENSE" /opt; then echo "The image contains a file with the license AGPL." >&2; exit 1; fi
cd /opt/julia && rm -rf share/doc share/julia/test include libexec/julia/7z lib/julia/libgit2.so*
cd /opt/julia/share/julia/compiled/v* && rm -rf Pkg REPL REPLExt Profile Distributed
