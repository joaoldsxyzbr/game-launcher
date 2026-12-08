#!/usr/bin/env bash
set -euo pipefail
umask 077
sdk="$ANDROID_HOME/build-tools/35.0.0"
src=app/build/outputs/apk/release/app-release-unsigned.apk
out="$RUNNER_TEMP/jogoteca-stable-fixtures"
mkdir -p "$out" stable-candidate
cp "$src" stable-candidate/Jogoteca-unsigned.apk
cp "$sdk/lib/apksigner.jar" "$sdk/zipalign" stable-candidate/
cp "$sdk/aapt2" stable-candidate/
(
  cd stable-candidate
  sha256sum Jogoteca-unsigned.apk apksigner.jar zipalign aapt2 > SHA256SUMS
)
cat stable-candidate/SHA256SUMS
keytool -genkeypair -storetype PKCS12 -alias fixture -keystore "$out/same.p12" \
  -storepass tempfixtureonly -keyalg RSA -validity 2 -dname "CN=Jogoteca Disposable CI" >/dev/null 2>&1
keytool -genkeypair -storetype PKCS12 -alias fixture -keystore "$out/foreign.p12" \
  -storepass tempfixtureonly -keyalg RSA -validity 2 -dname "CN=Jogoteca Different Disposable CI" >/dev/null 2>&1
sign() {
  "$sdk/zipalign" -P 16 -f 4 "$1" "$out/aligned.apk"
  "$sdk/apksigner" sign --ks "$out/$2.p12" --ks-pass pass:tempfixtureonly \
    --ks-key-alias fixture --out "$out/$3.apk" "$out/aligned.apk"
  "$sdk/apksigner" verify --print-certs "$out/$3.apk"
}
sign stable-candidate/Jogoteca-unsigned.apk same 0.2.2
gradle --no-daemon :app:assembleRelease -PjogotecaFixtureCode=5 -PjogotecaFixtureVersion=0.2.3
sign "$src" same 0.2.3
sign "$src" foreign foreign
echo "JOGOTECA_STABLE_FIXTURES=$out" >> "$GITHUB_ENV"
