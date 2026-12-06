#!/usr/bin/env bash
# Builds the signed release APK, pushes main and publishes a GitHub release with the APK.
# Usage: ./release.sh            (version taken from app/build.gradle.kts)
set -euo pipefail
cd "$(dirname "$0")"
export JAVA_HOME="${JAVA_HOME:-C:/Users/User/Tools/jdk/jdk-17.0.21.0.2+1}"
VER=$(grep -oP 'versionName = "\K[^"]+' app/build.gradle.kts)
./gradlew :app:testDebugUnitTest :app:assembleRelease -q
APK="veil-browser-$VER.apk"
cp app/build/outputs/apk/release/app-release.apk "$APK"
if ! git remote get-url origin >/dev/null 2>&1; then
  gh repo create bulu-dev/veil-browser --public --source . --remote origin \
    --description "Private Android browser: always private, PIN/fingerprint lock, encrypted tabs and logins. GeckoView + uBlock Origin."
fi
git push -u origin HEAD:main
gh release create "v$VER" "$APK" --title "Veil $VER" --notes-file "docs/release-notes-$VER.md"
rm -f "$APK"
