#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/.."
build=$(mktemp -d)
trap 'rm -rf -- "$build"' EXIT
if [[ -n ${JAVA_HOME:-} ]]; then
    jdk=$JAVA_HOME
else
    jdk=$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")
fi
compiler=${CXX:-c++}
engine=engine/src/main/cpp
fixture=test-target/src/main
jni=(-I"$jdk/include" -I"$jdk/include/linux")
"$compiler" -std=c++17 -shared -fPIC -fvisibility=hidden "${jni[@]}" \
    -DENGINE_TEST_BACKEND -DENGINE_VERSION='"0.1.0"' -DENGINE_ABI='"linux-host"' \
    "$engine/native_ping.cpp" "$engine/native_bridge.cpp" "$engine/fixture_accessors.cpp" "$engine/core/"*.cpp \
    "$engine/platform/module.cpp" -pthread -ldl -Wl,-soname,libbriandyy.so -o "$build/libbriandyy.so"
"$compiler" -std=c++17 -shared -fPIC "${jni[@]}" \
    "$fixture/cpp/target.cpp" -ldl -Wl,-soname,libtarget.so -o "$build/libtarget.so"
"$jdk/bin/javac" -d "$build" engine/src/main/java/dev/overlaykit/engine/NativeEngine.java \
    "$fixture/java/dev/overlaykit/target/TargetFixture.java" engine/tests/jni/BridgeTest.java
LD_LIBRARY_PATH="$build${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}" \
    "$jdk/bin/java" -Djava.library.path="$build" -cp "$build" dev.overlaykit.target.BridgeTest
