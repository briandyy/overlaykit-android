#!/usr/bin/env bash
set -euo pipefail
export LC_ALL=C

cd "$(dirname "${BASH_SOURCE[0]}")/../dist"
proof=engine-step-1
[[ $(sed -n 's/^Source commit: //p' "$proof/VERIFICATION.txt") == "$(git rev-parse HEAD)" ]] ||
    { printf 'Run engine-verify.sh for the current source commit.\n' >&2; exit 1; }
(cd "$proof" && sha256sum --check --strict SHA256SUMS)
temp=$(mktemp -d "$PWD/.engine-bundle.XXXXXX")
trap 'rm -rf -- "$temp"' EXIT
{
    printf '%s/SHA256SUMS\n' "$proof"
    sed -E "s|^[0-9a-f]{64}  |$proof/|" "$proof/SHA256SUMS"
} | zip -q "$temp/engine-step-1.zip" -@
unzip -tq "$temp/engine-step-1.zip"
mv "$temp/engine-step-1.zip" "$proof.zip"
sha256sum "$proof.zip"
