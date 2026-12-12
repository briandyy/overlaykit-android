#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/.."
build=$(mktemp -d)
trap 'rm -rf -- "$build"' EXIT
cmake_bin=${CMAKE:-cmake}
if ! "$cmake_bin" -S engine/src/main/cpp -B "$build" -DENGINE_HOST_TESTS=ON > "$build/build.log" 2>&1 ||
   ! "$cmake_bin" --build "$build" --parallel 2 >> "$build/build.log" 2>&1; then
    cat "$build/build.log" >&2
    exit 1
fi
"$build/engine_host_tests" "$build/libengine_fixture.so"
