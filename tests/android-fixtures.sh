#!/usr/bin/env bash
set -euo pipefail
: "${ANDROID_HOME:?}"
: "${1:?Pasta de saída necessária}"
out="$1"
mkdir -p "$out"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
sdk="$ANDROID_HOME/build-tools/35.0.0"
jar="$ANDROID_HOME/platforms/android-35/android.jar"
mkdir -p "$tmp/src" "$tmp/classes" "$tmp/dex"
cat > "$tmp/src/GameActivity.java" <<'JAVA'
package games.fixture;
import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;
public final class GameActivity extends Activity {
  @Override protected void onCreate(Bundle state) {
    super.onCreate(state);
    TextView label = new TextView(this);
    label.setText("Jogo fictício aberto");
    setContentView(label);
  }
}
JAVA
javac -source 8 -target 8 -cp "$jar" -d "$tmp/classes" "$tmp/src/GameActivity.java"
"$sdk/d8" --lib "$jar" --min-api 29 --output "$tmp/dex" "$tmp/classes/games/fixture/GameActivity.class"
keytool -genkeypair -alias fixture -keystore "$tmp/fixture.p12" -storetype PKCS12 -storepass temporaryfixture \
  -keyalg RSA -validity 2 -dname "CN=Disposable Jogoteca fixture" >/dev/null 2>&1
build() {
  local suffix="$1" label="$2" color="$3" shape="$4" category="$5"
  local p="$tmp/$suffix"
  mkdir -p "$p/res/drawable"
  cat > "$p/AndroidManifest.xml" <<XML
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="games.fixture.$suffix">
  <uses-sdk android:minSdkVersion="29" android:targetSdkVersion="35"/>
  <application android:label="$label" android:icon="@drawable/icon" $category>
    <activity android:name="games.fixture.GameActivity" android:exported="true">
      <intent-filter><action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LAUNCHER"/></intent-filter>
    </activity>
  </application>
</manifest>
XML
  cat > "$p/res/drawable/icon.xml" <<XML
<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="48dp" android:height="48dp" android:viewportWidth="48" android:viewportHeight="48">
    <path android:fillColor="$color" android:pathData="M10,2h28a8,8 0,0 1,8 8v28a8,8 0,0 1,-8 8H10a8,8 0,0 1,-8 -8V10a8,8 0,0 1,8 -8Z"/>
    <path android:fillColor="#102218" android:pathData="$shape"/>
</vector>
XML
  "$sdk/aapt2" compile --dir "$p/res" -o "$p/res.zip"
  "$sdk/aapt2" link -I "$jar" --manifest "$p/AndroidManifest.xml" -o "$p/unsigned.apk" "$p/res.zip"
  (cd "$tmp/dex" && zip -q -j "$p/unsigned.apk" classes.dex)
  "$sdk/zipalign" -f 4 "$p/unsigned.apk" "$p/aligned.apk"
  "$sdk/apksigner" sign --ks "$tmp/fixture.p12" --ks-pass pass:temporaryfixture --out "$out/$suffix.apk" "$p/aligned.apk"
}
if [[ "${2:-}" == scroll ]]; then
  for n in $(seq -w 1 23); do
    build "extra$n" "ZZ Jogo $n" '#C9B5FF' 'M11,30L34,12 29,37 23,29 17,35Z' 'android:appCategory="game"'
  done
  exit 0
fi
build orbital 'Orbital Drift' '#A8C9FF' 'M11,30L34,12 29,37 23,29 17,35Z' 'android:appCategory="game"'
build neon 'Neon Circuit' '#DCFD84' 'M26,8L12,27h10l-2,13 16,-21H24Z' 'android:appCategory="game"'
build pixel 'Pixel Dungeons' '#CFBBFF' 'M12,14h24v20H12zM17,20v8h4v-8zM27,20v8h4v-8z' 'android:appCategory="game"'
build retro 'Retrô de teste' '#FFD6A0' 'M11,15h26v18H11zM17,22h6v-3h3v3h4v3h-4v4h-3v-4h-6z' ''
build simulador 'Simulador de teste' '#A4E9F5' 'M9,12h30v24H9zM19,16v16h10V16z' ''
