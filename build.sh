#!/usr/bin/env bash
# Builds the GEEPS APK.
# Usage: ./build.sh            -> build out/GEEPS.apk
#        ./build.sh install    -> build and install on a USB-connected phone (adb)
set -euo pipefail
export JAVA_HOME="${JAVA_HOME:-$HOME/.local/share/mise/installs/java/temurin-21}"
cd "$(dirname "$0")"
./gradlew --quiet assembleDebug
mkdir -p out
cp app/build/outputs/apk/debug/app-debug.apk out/GEEPS.apk
echo "APK: $(pwd)/out/GEEPS.apk"
if [[ "${1:-}" == install ]]; then adb install -r out/GEEPS.apk; fi
if [[ "${1:-}" == release ]]; then
  ./gradlew --quiet bundleRelease
  cp app/build/outputs/bundle/release/app-release.aab out/com.geeps.myapp.aab
  echo "AAB: $(pwd)/out/com.geeps.myapp.aab"
fi
