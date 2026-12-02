#!/usr/bin/env bash
# Signs an unsigned NorthEast release APK with your own key, without Gradle or the Android SDK.
# Needs only Java (keytool + java) and apksigner.jar (printed by the "Debug APK in log" workflow,
# or found in any Android SDK at build-tools/<version>/lib/apksigner.jar).
#
#   tools/sign-release.sh new-key  [keys-dir]                   create a key + keystore.properties (once)
#   tools/sign-release.sh sign     <unsigned.apk> <out.apk>     sign with keystore.properties
#
# Environment: KEYSTORE_PROPERTIES (default ./keystore.properties), APKSIGNER (default ./apksigner.jar),
# KEYSTORE_FILE (overrides storeFile, e.g. when the folder is mounted at another path).
# The password is generated locally and written only to keystore.properties: it is never printed.
# Never commit keystore.properties or the .jks file (both are git-ignored).
set -euo pipefail

PROPS="${KEYSTORE_PROPERTIES:-./keystore.properties}"
APKSIGNER="${APKSIGNER:-./apksigner.jar}"

prop() { grep -E "^$1=" "$PROPS" | head -1 | cut -d= -f2-; }

case "${1:-}" in
  new-key)
    DIR="${2:-./keys}"
    KS="$DIR/northeast-release.jks"
    [ -e "$KS" ] && { echo "!! $KS already exists. Not overwriting a signing key." >&2; exit 1; }
    [ -e "$PROPS" ] && { echo "!! $PROPS already exists. Not overwriting it." >&2; exit 1; }
    mkdir -p "$DIR"; chmod 700 "$DIR"
    umask 077
    PASS=$(openssl rand -base64 33 | tr -d '/+=\n' | cut -c1-32)
    export NE_PASS="$PASS"
    # PKCS12 keystores use one password for the store and the key.
    keytool -genkeypair -keystore "$KS" -storetype PKCS12 -alias northeast \
      -keyalg RSA -keysize 4096 -validity 10000 \
      -dname "CN=NorthEast Launcher" \
      -storepass:env NE_PASS -keypass:env NE_PASS 2>&1 | grep -v "^Picked up" || true
    [ -s "$KS" ] || { echo "!! keytool failed" >&2; exit 1; }
    {
      echo "# NorthEast release signing. KEEP PRIVATE. Back up this file and the .jks together."
      echo "# Losing either means future updates can't install over the current app."
      echo "storeFile=$(cd "$DIR" && pwd)/northeast-release.jks"
      echo "storePassword=$PASS"
      echo "keyAlias=northeast"
      echo "keyPassword=$PASS"
    } > "$PROPS"
    chmod 600 "$PROPS" "$KS"
    echo "==> Created $KS and $PROPS (password generated locally, not shown)."
    keytool -list -keystore "$KS" -storepass:env NE_PASS 2>/dev/null | grep -iE "fingerprint|northeast" || true
    ;;
  sign)
    IN="${2:?unsigned APK}"; OUT="${3:?output APK}"
    [ -f "$PROPS" ] || { echo "!! $PROPS not found. Run: $0 new-key" >&2; exit 1; }
    [ -f "$APKSIGNER" ] || { echo "!! apksigner.jar not found at $APKSIGNER" >&2; exit 1; }
    [ -e "$OUT" ] && { echo "!! $OUT already exists; choose a new name (e.g. app-release-<version>.apk)" >&2; exit 1; }
    # v4 signing is off: it only adds an .idsig file used for incremental installs.
    if ! LOG=$(NE_PASS=$(prop storePassword) NE_KEYPASS=$(prop keyPassword) \
      java -jar "$APKSIGNER" sign --ks "${KEYSTORE_FILE:-$(prop storeFile)}" --ks-key-alias "$(prop keyAlias)" \
        --ks-pass env:NE_PASS --key-pass env:NE_KEYPASS --v4-signing-enabled false --out "$OUT" "$IN" 2>&1); then
      printf '%s\n' "$LOG" | grep -v "^Picked up" >&2
      echo "!! signing failed" >&2; exit 1
    fi
    java -jar "$APKSIGNER" verify --print-certs "$OUT" 2>&1 | grep -v "^Picked up" | grep -E "certificate (DN|SHA-256 digest)" | sort -u
    echo "==> Signed: $OUT"
    ;;
  *)
    sed -n '2,12p' "$0"; exit 1 ;;
esac
