#!/usr/bin/env bash
# Emulator smoke test: installs the debug APK, walks through the main screens using the
# debug-only demo mode, prints compact screenshots into the log and fails on any crash.
set -u

APK="${1:-app/build/outputs/apk/debug/app-debug.apk}"
PKG=app.grams.debug
ACT=app.grams.MainActivity
OUT=screens
mkdir -p "$OUT"

adb wait-for-device
adb shell 'while [[ -z $(getprop sys.boot_completed) ]]; do sleep 1; done'
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
# The emulator's launcher sometimes ANRs right after boot; keep system dialogs out of the shots.
adb shell settings put global hide_error_dialogs 1
adb shell settings put global anr_show_background 0
sleep 15
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null 2>&1

# A small camera roll to look at.
adb shell mkdir -p /sdcard/DCIM/Camera
for f in sample/*.jpg; do adb push "$f" /sdcard/DCIM/Camera/ >/dev/null; done
for f in sample/*.jpg; do
  adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file:///sdcard/DCIM/Camera/$(basename "$f")" >/dev/null 2>&1
done
# Wait until MediaStore has indexed the pushed photos.
for i in $(seq 1 45); do
  n=$(adb shell content query --uri content://media/external/images/media --projection _id 2>/dev/null | grep -c "Row:")
  echo "indexed: $n"
  [ "$n" -ge 18 ] && break
  sleep 2
done

adb install -r -g "$APK"
adb logcat -c

shot() {
  sleep "${2:-3}"
  adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null 2>&1
  adb exec-out screencap -p > "$OUT/$1.png"
  convert "$OUT/$1.png" -resize 380x -quality 68 "$OUT/$1.jpg"
  echo "SHOT:$1:$(base64 -w0 "$OUT/$1.jpg")"
}

launch() {
  adb shell am force-stop "$PKG"
  adb shell am start -W -n "$PKG/$ACT" "$@" >/dev/null
}

launch
shot 01-welcome 5
adb shell input tap 540 2215
shot 02-bot-step 3

launch --ez demo true --ei tab 0 --es theme LIGHT
shot 03-library-light 8
adb shell input tap 150 1150
shot 04-viewer 4
adb shell input tap 1000 140
shot 05-viewer-info 2
adb shell input keyevent KEYCODE_BACK
adb shell input keyevent KEYCODE_BACK
sleep 1
adb shell input swipe 540 1700 540 700 400
shot 05b-library-scrolled 3

launch --ez demo true --ei tab 1 --es theme LIGHT
shot 06-sync-light 6
adb shell input swipe 540 1900 540 600 400
shot 07-sync-scrolled 3

launch --ez demo true --ei tab 2 --es theme LIGHT
shot 08-settings-light 6

launch --ez demo true --ei tab 0 --es theme DARK
shot 09-library-dark 8
launch --ez demo true --ei tab 1 --es theme DARK
shot 10-sync-dark 6
launch --ez demo true --ei tab 2 --es theme DARK
shot 11-settings-dark 6

echo "===== crash buffer"
CRASHES=$(adb logcat -d -b crash)
echo "$CRASHES" | tail -80
echo "===== app log"
adb logcat -d | grep -E "AndroidRuntime|FATAL|RuntimeShader|app.grams|WM-|Compose" | tail -60

if echo "$CRASHES" | grep -q "$PKG"; then
  echo "App crashed during the smoke test"
  exit 1
fi
exit 0
