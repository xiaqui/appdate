#!/usr/bin/env bash
# Run only in the trusted signing job. The product build job hands over one APK.
set -euo pipefail
umask 077
test "$#" = 2
INPUT_APK=$1
OUTPUT_APK=$2
test -f "$INPUT_APK"
test ! -e "$OUTPUT_APK"
SCRIPT_DIR=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
export PYTHONPATH="$SCRIPT_DIR"
B="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}/build-tools/35.0.0"
export APPDATE_BUILD_TOOLS="$B"
python3 - "$INPUT_APK" <<'PY'
import os, sys
from pathlib import Path
from delivery_apk import check_unsigned, verify_identity
apk = Path(sys.argv[1])
check_unsigned(apk)
verify_identity(Path(os.environ['APPDATE_BUILD_TOOLS']), apk,
                (int(os.environ['VERSION_CODE']), os.environ['VERSION_NAME']))
PY
test -n "$KEYSTORE_BASE64"
test -n "$ANDROID_KEYSTORE_PASSWORD"
test -n "$ANDROID_KEY_ALIAS"
test -n "$ANDROID_KEY_PASSWORD"
KEYDIR=$(mktemp -d "${RUNNER_TEMP:-${TMPDIR:-/tmp}}/appdate-sign.XXXXXXXX")
trap 'rm -rf -- "$KEYDIR"' EXIT
"$B/zipalign" -f 4 "$INPUT_APK" "$KEYDIR/aligned.apk"
printf '%s' "$KEYSTORE_BASE64" | base64 --decode > "$KEYDIR/signing.jks"
unset KEYSTORE_BASE64
ACTUAL=$(keytool -exportcert -keystore "$KEYDIR/signing.jks" \
  -storepass:env ANDROID_KEYSTORE_PASSWORD -alias "$ANDROID_KEY_ALIAS" | sha256sum | cut -d' ' -f1)
if [[ -n "${APPROVED_SIGNER_SHA256:-}" ]]; then
  [[ "$APPROVED_SIGNER_SHA256" =~ ^[0-9a-fA-F]{64}$ ]]
  test "$ACTUAL" = "${APPROVED_SIGNER_SHA256,,}"
fi
"$B/apksigner" sign --ks "$KEYDIR/signing.jks" --ks-key-alias "$ANDROID_KEY_ALIAS" \
  --ks-pass env:ANDROID_KEYSTORE_PASSWORD --key-pass env:ANDROID_KEY_PASSWORD \
  --min-sdk-version 23 --v1-signing-enabled true --v2-signing-enabled true \
  --v4-signing-enabled false --out "$OUTPUT_APK" "$KEYDIR/aligned.apk"
python3 - "$OUTPUT_APK" "$ACTUAL" <<'PY'
import os, subprocess, sys
from pathlib import Path
from delivery_apk import check_signer, verify_identity
b = Path(os.environ['APPDATE_BUILD_TOOLS'])
apk = Path(sys.argv[1])
verify_identity(b, apk, (int(os.environ['VERSION_CODE']), os.environ['VERSION_NAME']))
report = subprocess.check_output([b / 'apksigner', 'verify', '--verbose', '--print-certs',
                                  '--min-sdk-version', '23', apk], text=True)
check_signer(report.splitlines(), sys.argv[2])
PY
if [[ -n "${GITHUB_OUTPUT:-}" ]]; then printf 'signer=%s\n' "$ACTUAL" >> "$GITHUB_OUTPUT"; fi
printf 'signer=%s\n' "$ACTUAL"
