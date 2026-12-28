#!/usr/bin/env bash
set -euo pipefail
umask 077
proof="$(mktemp -d "$RUNNER_TEMP/nutrichad-signing-proof.XXXXXX")"
trap 'rm -rf -- "$proof"' EXIT
export proof
python3 - <<'PY'
from pathlib import Path
from textwrap import dedent
import os, re
target=Path(os.environ["proof"])
raw=Path(".github/workflows/android-release-sign.yml").read_text()
sign=raw.split("      - id: sign_apk\n",1)[1].split("      - uses: actions/upload-artifact",1)[0].split("        run: |\n",1)[1]
verify=raw.split("      - name: Require successful CI for this exact main commit\n",1)[1].split("      - uses: actions/checkout",1)[0].split("        run: |\n",1)[1]
(target/"sign.sh").write_text(dedent(sign))
(target/"verify-ci.sh").write_text(dedent(verify))
assert "@11bd71901bbe5b1630ceea73d27597364c9af683" in raw
assert set(re.findall(r"^  ([a-z_]+):$",raw.split("jobs:",1)[1],re.M))=={"unsigned","sign"}
PY
tested=1172bc08b0c60c237bc1757e4c9aafaaa2004840
apk="$PWD/app/build/outputs/apk/release/app-release-unsigned.apk"
expected="$(sha256sum "$apk" | cut -d' ' -f1)"
export VERSION_CODE=31 VERSION_NAME=0.4.21
env GITHUB_SHA="$tested" CI_RUN_ID=51989058083 bash "$proof/verify-ci.sh"
if env GITHUB_SHA="$tested" CI_RUN_ID=51989122921 bash "$proof/verify-ci.sh"; then
  echo 'CI gate accepted tag run; expected denial' >&2
  exit 1
fi
echo 'CI gate: accepts exact successful main run; rejects tag run for the same SHA.'
for kind in JKS PKCS12; do
  dir="$proof/$kind"
  mkdir -p "$dir/unsigned"
  cp "$apk" "$dir/unsigned/NutriChad-unsigned.apk"
  alias=fixture
  pass=synthetic-fixture-only
  keytool -genkeypair -storetype "$kind" -keystore "$dir/dummy.keystore" -alias "$alias" \
    -storepass "$pass" -keypass "$pass" -keyalg RSA -keysize 2048 -validity 1 \
    -dname "CN=Disposable CI fixture" >/dev/null 2>&1
  cert="$(keytool -exportcert -storetype "$kind" -keystore "$dir/dummy.keystore" -alias "$alias" \
    -storepass "$pass" | sha256sum | cut -d' ' -f1)"
  b64="$(base64 -w0 "$dir/dummy.keystore")"
  sed -E "s/^pinned_cert=[[:xdigit:]]{64}$/pinned_cert=$cert/" "$proof/sign.sh" > "$dir/dummy-sign.sh"
  (
    cd "$dir"
    export UNSIGNED_SHA256="$expected" ANDROID_SIGNING_KEYSTORE_TYPE="$kind"
    export ANDROID_SIGNING_KEYSTORE_B64="$b64" ANDROID_SIGNING_KEY_ALIAS="$alias"
    export ANDROID_SIGNING_STORE_PASSWORD="$pass" ANDROID_SIGNING_KEY_PASSWORD="$pass"
    export GITHUB_OUTPUT="$dir/output" GITHUB_STEP_SUMMARY="$dir/summary"
    test "$cert" != 59af1f3edffe4e3b96b3a5fda16eaa61c74b40d42ff50ac751193e1c4f1c9f79
    if bash "$proof/sign.sh" > "$dir/negative.log" 2>&1; then
      echo 'Historical signer check accepted a disposable key.' >&2
      exit 1
    fi
    grep -F 'APK signer does not match the previous published NutriChad certificate.' "$dir/negative.log"
    test ! -e signed/NutriChad-0.4.21.apk
    bash "$dir/dummy-sign.sh"
    test -f signed/NutriChad-0.4.21.apk
    grep -Fq "$cert" "$dir/summary"
    ! grep -Fq "$b64" "$dir/summary"
    ! grep -Fq "$pass" "$dir/summary"
    build_tools="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}/build-tools/35.0.0"
    "$build_tools/apksigner" verify signed/NutriChad-0.4.21.apk
    echo "$kind: unsigned → signed, package/cert verified, wrong cert rejected."
  )
done
