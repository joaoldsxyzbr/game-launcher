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
curl --fail --location --retry 4 --silent --show-error \
  https://github.com/joaoldsxyzbr/game-launcher/releases/download/v0.2.2/Jogoteca.apk -o "$out/0.2.2-public.apk"
printf '%s  %s\n' '2f3e8c64eeb1130547290e32163143e4af61269ec5186f006d5c1306bf9724ce' "$out/0.2.2-public.apk" | sha256sum -c -
"$sdk/apksigner" verify --print-certs "$out/0.2.2-public.apk" | \
  grep -F 'Signer #1 certificate SHA-256 digest: e3ad92c7d91d916a3fde081f0929805c3f6a6098d00ac362eb18330525a9d6e3'
# The released binary is re-signed only for this disposable regression test.
sign "$out/0.2.2-public.apk" same 0.2.2
sign stable-candidate/Jogoteca-unsigned.apk same 0.2.3
sign stable-candidate/Jogoteca-unsigned.apk foreign foreign
echo "JOGOTECA_STABLE_FIXTURES=$out" >> "$GITHUB_ENV"
