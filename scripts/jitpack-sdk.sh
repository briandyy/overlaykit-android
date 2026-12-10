#!/usr/bin/env bash
# Installs the SDK platform this project compiles against, if JitPack's image lacks it.
set -u
for candidate in \
  "${ANDROID_HOME:-}/cmdline-tools/latest/bin/sdkmanager" \
  "${ANDROID_HOME:-}"/cmdline-tools/*/bin/sdkmanager \
  "${ANDROID_HOME:-}/tools/bin/sdkmanager"; do
  if [ -x "$candidate" ]; then
    echo "Using $candidate"
    yes | "$candidate" --install "platforms;android-37.0" "build-tools;37.0.0" > /dev/null || true
    exit 0
  fi
done
echo "sdkmanager not found under ANDROID_HOME=${ANDROID_HOME:-unset}; continuing, Gradle may download what it needs."
