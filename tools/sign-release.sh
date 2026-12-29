#!/usr/bin/env bash
# Builds the release and signs it with the final key. The key lives outside this project, see KEY below.
# Lineage: phones that still have a build with the old test key accept this one as an update.
set -euo pipefail
cd "$(dirname "$0")/.."
KEY="${LIFESTYLE_KEY:-$HOME/LifestyleTracker-key}"
SDK="${ANDROID_HOME:-$LOCALAPPDATA/Android/Sdk}"
JAVA="${JAVA_HOME:?Set JAVA_HOME first}/bin/java"
VERSION=$(grep -oE 'versionName = "[^"]+"' app/build.gradle.kts | cut -d'"' -f2)
TOOLS=$(ls -d "$(cygpath -u "$SDK" 2>/dev/null || echo "$SDK")"/build-tools/*/ | tail -1)
win() { cygpath -m "$1" 2>/dev/null || echo "$1"; }
[ "${1:-}" = "--no-build" ] || ./gradlew testDebugUnitTest assembleRelease
sign() { # in, out
  "$JAVA" --enable-native-access=ALL-UNNAMED -jar "$(win "$TOOLS/lib/apksigner.jar")" sign --out "$(win "$2")" --lineage "$(win "$KEY/lineage.bin")" --rotation-min-sdk-version 28 \
    --ks "$(win "$KEY/old-test-key.keystore")" --ks-pass "file:$(win "$KEY/old-test-key-password.txt")" \
    --next-signer --ks "$(win "$KEY/release.jks")" --ks-pass "file:$(win "$KEY/password.txt")" "$(win "$1")"
}
mkdir -p dist
sign "${IN:-app/build/outputs/apk/release/app-release.apk}" "${OUT:-dist/LifestyleTracker-$VERSION.apk}"
rm -f dist/*.idsig
( cd dist && sha256sum ./*.apk )
