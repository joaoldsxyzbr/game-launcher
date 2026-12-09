#!/usr/bin/env bash
set -euo pipefail
: "${ANDROID_HOME:?}"
tools="$(command -v sdkmanager || find "$ANDROID_HOME/cmdline-tools" -type f -name sdkmanager -print -quit)"
image='system-images;android-35;google_apis;x86_64'
"$tools" --sdk_root="$ANDROID_HOME" --install 'platform-tools' 'emulator' "$image"
export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"
export ANDROID_USER_HOME="$RUNNER_TEMP/jogoteca-user/.android"
export ANDROID_EMULATOR_HOME="$ANDROID_USER_HOME"
export ANDROID_SDK_HOME="$RUNNER_TEMP/jogoteca-user"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
mkdir -p "$ANDROID_AVD_HOME"
printf 'no\n' | "$(dirname "$tools")/avdmanager" create avd --name jogoteca-ci --package "$image" --force
emulator -list-avds | grep -Fx jogoteca-ci
emulator -accel-check
adb start-server
emulator -avd jogoteca-ci -port 5554 -no-window -no-snapshot -no-audio -no-boot-anim \
  -gpu swiftshader_indirect >"$RUNNER_TEMP/jogoteca-emulator.log" 2>&1 &
pid=$!
serial=emulator-5554
trap 'timeout 10 adb -s "$serial" emu kill || kill "$pid" 2>/dev/null || true' EXIT
deadline=$((SECONDS + 360))
until [[ "$(timeout 5 adb -s "$serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)" == 1 ]] &&
      timeout 5 adb -s "$serial" shell cmd package path android >/dev/null 2>&1; do
  if ((SECONDS >= deadline)) || ! kill -0 "$pid" 2>/dev/null; then
    tail -100 "$RUNNER_TEMP/jogoteca-emulator.log"
    exit 1
  fi
  sleep 2
done
adb -s "$serial" shell 'wm dismiss-keyguard; input keyevent 82; wm size 1080x2200; wm density 420; settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 0'
bash tests/android-fixtures.sh "$RUNNER_TEMP/jogoteca-fixtures"
for apk in "$RUNNER_TEMP/jogoteca-fixtures/"*.apk; do adb -s "$serial" install "$apk"; done
adb -s "$serial" install app/build/outputs/apk/debug/app-debug.apk
python3 tests/android-ui.py "$serial" android-smoke || {
  adb -s "$serial" logcat -b crash -d || true
  adb -s "$serial" exec-out screencap -p > android-smoke/falha.png || true
  exit 1
}

adb -s "$serial" install app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
runner='br.com.limalabs.jogoteca.nexttest.test/br.com.limalabs.jogoteca.LoadingCatInstrumentation'
for scale in 0 1; do
  adb -s "$serial" shell settings put global animator_duration_scale "$scale"
  adb -s "$serial" shell am force-stop br.com.limalabs.jogoteca.nexttest
  result="$(adb -s "$serial" shell am instrument -w -r -e startup single "$runner")"
  printf '%s\n' "$result"
  grep -F 'PASS header:' <<<"$result"
  grep -F 'INSTRUMENTATION_CODE: -1' <<<"$result"
  if [[ "$scale" == 1 ]]; then
    grep -F 'INSTRUMENTATION_RESULT: capture=' <<<"$result"
  else
    ! grep -F 'INSTRUMENTATION_RESULT: capture=' <<<"$result"
  fi
done
adb -s "$serial" shell settings put global animator_duration_scale 0

bash tests/android-fixtures.sh "$RUNNER_TEMP/jogoteca-scroll-fixtures" scroll
for apk in "$RUNNER_TEMP/jogoteca-scroll-fixtures/"*.apk; do adb -s "$serial" install "$apk"; done
adb -s "$serial" shell am force-stop br.com.limalabs.jogoteca.nexttest
python3 tests/android-scroll.py "$serial" android-smoke

if [[ -n "${JOGOTECA_STABLE_FIXTURES:-}" ]]; then
  python3 tests/android-upgrade.py "$serial" android-smoke \
    "$JOGOTECA_STABLE_FIXTURES/0.2.3.apk" "$JOGOTECA_STABLE_FIXTURES/0.2.4.apk" \
    "$JOGOTECA_STABLE_FIXTURES/foreign.apk"
fi

# Fresh debug preferences for organization tests (isolated emulator only).
adb -s "$serial" shell pm clear br.com.limalabs.jogoteca.nexttest
bash tests/android-cover-fixture.sh "$RUNNER_TEMP/jogoteca-cover.apk"
adb -s "$serial" install "$RUNNER_TEMP/jogoteca-cover.apk"
python3 tests/android-organization.py "$serial" android-smoke || {
  adb -s "$serial" logcat -b crash -d || true
  adb -s "$serial" exec-out screencap -p > android-smoke/falha-organizacao.png || true
  exit 1
}

# Compare both builds on the same emulator with the same 28 installed games and cover.
baseline=8fce6716ae5c8c8eab3145f977d8c5760d839e49
base_dir="$RUNNER_TEMP/jogoteca-benchmark-baseline"
git fetch --no-tags --depth=1 origin "$baseline"
mkdir -p "$base_dir"
git archive "$baseline" | tar -x -C "$base_dir"
env -u ANDROID_USER_HOME -u ANDROID_SDK_HOME gradle --no-daemon -p "$base_dir" :app:assembleDebug
adb -s "$serial" shell wm user-rotation lock 0
python3 tests/android-benchmark.py "$serial" "$base_dir/app/build/outputs/apk/debug/app-debug.apk" \
  app/build/outputs/apk/debug/app-debug.apk "$RUNNER_TEMP/jogoteca-perf"
python3 tests/benchmark-summary.py \
  --baseline "$RUNNER_TEMP/jogoteca-perf"/baseline-*.txt \
  --candidate "$RUNNER_TEMP/jogoteca-perf"/candidate-*.txt
