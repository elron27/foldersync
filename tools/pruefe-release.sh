#!/bin/bash
# Prüft eine fertige APK und ihre Bausteine. Aufruf: pruefe-release.sh <APK>
set -euo pipefail
cd "$(dirname "$0")/.."
BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
melde() { echo "FEHLER: $*" >&2; exit 1; }

INFO=$("$BT/aapt2" dump badging "$1")
grep -qE "^(minS|s)dkVersion:'34'" <<<"$INFO" || melde "Mindestversion ist nicht Android 14 (API 34)"
grep -q "^targetSdkVersion:'37'" <<<"$INFO" || melde "Zielversion ist nicht Android 17 (API 37)"
echo "ok: Mindestversion 34, Zielversion 37"

# Erlaubt sind nur bekannte Bausteine. Eine neue Gruppe fällt hier auf, bevor sie Werbung oder Statistik mitbringt.
GRUPPEN=$(./gradlew -q :app:dependencies --configuration releaseRuntimeClasspath | grep -oE '[a-z][A-Za-z0-9.-]+:[A-Za-z0-9._-]+:' | cut -d: -f1 | sort -u)
FREMD=$(grep -vE '^(androidx(\..+)?|org\.jetbrains(\..+)?|com\.hierynomus|org\.bouncycastle|net\.engio|org\.slf4j|org\.jspecify|com\.google\.guava)$' <<<"$GRUPPEN" || true)
[ -n "$GRUPPEN" ] || melde "keine Liste der Bausteine"
[ -z "$FREMD" ] || melde "unbekannte Bausteine: $FREMD"
echo "ok: nur bekannte Bausteine"

if git log --all --name-only --format= | grep -iE '\.(jks|keystore|p12|pfx)$'; then melde "ein Schlüssel liegt in der Git-Historie"; fi
if git log --all -p --format= -- . ':!tools/pruefe-release.sh' | grep -E '^\+.*(BEGIN [A-Z ]*PRIVATE KEY|(KEYSTORE_PASSWORT|storePassword|keyPassword)[" ]*[:=] *"[^"$]+")'; then melde "Zugangsdaten in der Git-Historie"; fi
echo "ok: kein Schlüssel in der Git-Historie"

if [ -n "${APP_KEYSTORE:-}" ]; then "$BT/apksigner" verify --print-certs "$1" | grep 'SHA-256 digest' | head -1; fi
