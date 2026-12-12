#!/usr/bin/env bash
set -euo pipefail
export LC_ALL=C

cd "$(dirname "${BASH_SOURCE[0]}")/.."
root=$PWD
mkdir -p dist
work=$(mktemp -d "$root/dist/.engine-verify.XXXXXX")
trap 'rm -rf -- "$work"' EXIT
proof="$work/engine-step-1"
mkdir -p "$proof"

fail() {
    printf 'Engine verification failed: %s\n' "$*" >&2
    exit 1
}

./gradlew clean > "$work/clean.log" 2>&1 || { cat "$work/clean.log" >&2; exit 1; }
./gradlew :engine:assembleRelease :sample:assembleRelease :engine:test --info > "$work/build.log" 2>&1 ||
    { cat "$work/build.log" >&2; exit 1; }

cp engine/build/outputs/aar/engine-release.aar "$proof/"
cp sample/build/outputs/apk/release/sample-release.apk "$proof/overlaykit-demo-release.apk"
: > "$proof/READELF.txt"
: > "$proof/STRIP-LOG.txt"

inspect() {
    local file=$1 label=$2 class=$3 machine=$4
    local headers dynamic symbols segments sections debug alignment segment
    headers=$(readelf -hW "$file")
    dynamic=$(readelf -dW "$file")
    symbols=$(readelf --dyn-syms -W "$file")
    segments=$(readelf -lW "$file")
    sections=$(readelf -SW "$file")

    grep -Eq "Class:[[:space:]]+${class}$" <<< "$headers" ||
        fail "$label has the wrong ELF class"
    grep -Eq "Machine:[[:space:]]+${machine}$" <<< "$headers" ||
        fail "$label has the wrong ELF machine"
    grep -Eq '\(SONAME\).*\[libbriandyy\.so\]' <<< "$dynamic" ||
        fail "$label has the wrong SONAME"
    grep -Eq '[[:space:]]GLOBAL[[:space:]]+DEFAULT[[:space:]]+[0-9]+[[:space:]]+Java_dev_overlaykit_engine_NativeEngine_nativePing$' <<< "$symbols" ||
        fail "$label is missing the exported JNI ping"
    if grep -Eq '[[:space:]](engine_fixture_|Java_dev_overlaykit_target_BridgeTest_)[^[:space:]]+' <<< "$symbols"; then
        fail "$label exports a fixture symbol"
    fi
    segment=$(awk '$1 == "LOAD" { print $NF }' <<< "$segments")
    [[ -n $segment ]] || fail "$label has no LOAD segments"
    while read -r alignment; do
        [[ $alignment =~ ^0x[0-9a-fA-F]+$ ]] || fail "$label has invalid LOAD alignment"
        (( alignment >= 0x4000 )) || fail "$label has LOAD alignment $alignment"
    done <<< "$segment"

    debug=$(grep -E '[[:space:]]\.(debug_[^[:space:]]+|symtab)[[:space:]]' <<< "$sections" || :)
    [[ -z $debug ]] || fail "$label contains debug sections or .symtab"

    {
        printf '%s\n\n$ readelf -hW\n%s\n\n$ readelf -dW\n%s\n' "$label" "$headers" "$dynamic"
        printf '\n$ readelf --dyn-syms -W | grep -E "Java_|JNI_OnLoad"\n'
        grep -E 'Java_|JNI_OnLoad' <<< "$symbols"
        printf '\n$ readelf -lW | grep -E "LOAD|GNU_STACK"\n'
        grep -E 'LOAD|GNU_STACK' <<< "$segments"
        printf '\n$ readelf -SW | grep -E "debug|symtab"\n'
        grep -E 'debug|symtab' <<< "$sections" || printf '[No matches]\n'
        printf '\n'
    } >> "$proof/READELF.txt"
}

abis=(arm64-v8a armeabi-v7a x86_64 x86)
classes=(ELF64 ELF32 ELF64 ELF32)
machines=(AArch64 ARM 'Advanced Micro Devices X86-64' 'Intel 80386')
{
    printf '%-13s %11s %11s %8s %8s %9s\n' ABI 'AAR bytes' 'APK bytes' JNI Stripped SHA256
    for i in "${!abis[@]}"; do
        abi=${abis[$i]}
        aar="$proof/jni/$abi/libbriandyy.so"
        apk="$work/apk/$abi/libbriandyy.so"
        mkdir -p "$(dirname "$aar")" "$(dirname "$apk")"
        unzip -p "$proof/engine-release.aar" "jni/$abi/libbriandyy.so" > "$aar"
        unzip -p "$proof/overlaykit-demo-release.apk" "lib/$abi/libbriandyy.so" > "$apk"
        inspect "$aar" "AAR | jni/$abi/libbriandyy.so" "${classes[$i]}" "${machines[$i]}"
        inspect "$apk" "APK | lib/$abi/libbriandyy.so" "${classes[$i]}" "${machines[$i]}"

        aar_hash=$(sha256sum "$aar")
        apk_hash=$(sha256sum "$apk")
        [[ ${aar_hash%% *} == "${apk_hash%% *}" ]] || fail "$abi has different AAR and APK SHA-256 hashes"
        printf '%-13s %11d %11d %8s %8s %9s\n' "$abi" "$(wc -c < "$aar")" "$(wc -c < "$apk")" yes yes match

        for module in engine sample; do
            awk -v module="/$module Command:" -v abi="/out/lib/$abi/libbriandyy.so" '
                /^Starting process / && /llvm-strip/ && /--strip-unneeded/ &&
                index($0, module) && index($0, abi) { print; found = 1 }
                END { if (!found) exit 1 }
            ' "$work/build.log" >> "$proof/STRIP-LOG.txt" ||
                fail "missing Gradle llvm-strip command for :$module $abi"
        done
    done
} > "$work/table.txt"

{
    printf 'OverlayKit native engine step 1\nSource commit: %s\n\n' "$(git rev-parse HEAD)"
    printf '%s\n' './gradlew clean' './gradlew :engine:assembleRelease :sample:assembleRelease :engine:test --info'
    printf '\n'
    grep '^BUILD SUCCESSFUL' "$work/clean.log"
    grep '^BUILD SUCCESSFUL' "$work/build.log"
    printf '\n'
    ./gradlew --version | grep -E '^(Gradle |Launcher JVM:|Daemon JVM:)'
    grep 'Resolved plugin.*com.android.application.*version' "$work/build.log"
    grep -m 1 'android.ndkVersion from module build.gradle is' "$work/build.log"
    printf '\n'
    cat "$work/table.txt"
    printf '\n%s\n' 'Gradle and readelf ran in the sandbox. Both packages were inspected for all four ABIs.'         'No device runtime test or GitHub Actions job ran. GitHub Actions is paused for the billing lock.'
} > "$proof/VERIFICATION.txt"

(
    cd "$proof"
    find . -type f ! -name SHA256SUMS -printf '%P\n' | sort | xargs -r sha256sum > SHA256SUMS
    sha256sum --check --status SHA256SUMS
)
rm -rf -- "$root/dist/engine-step-1"
mv "$proof" "$root/dist/engine-step-1"
cat "$work/table.txt"
