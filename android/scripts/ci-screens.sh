#!/usr/bin/env bash
# Opens the app's screens in a running emulator and saves a screenshot of each.
# Usage: DEMO_TOKEN=… android/scripts/ci-screens.sh <app-debug.apk> <output dir>
#
# SCREENS: space-separated names of AppModel.openScreenshotRoute(). Options go in front, joined by
# commas: "dark/home", "el/line:oasa:314", "dark,el/panel"; "video/pin:37.98,23.73" also records it.
set -uo pipefail
apk="$1"
out="$2"
pkg=gr.hypertransit.app
port="${BACKEND_PORT:-3000}"
default="signin home panel lines
  line:oasa:040 line:oasa:314 line:oasa:314~1@collapsed line:stasy:M3@collapsed line:oasa:040@closed
  station:stasy:συνταγμα-metro stop:oasa:10361 video/pin:37.9871,23.7318
  plan alerts profile whitelist about
  dark/home dark/panel dark/line:oasa:314 el/panel el/profile"
mkdir -p "$out"

# The width of the iPhone in design references, so both can be put side by side.
adb shell wm size 804x1748
adb shell wm density 320
adb shell settings put global sysui_demo_allowed 1
adb reverse "tcp:$port" "tcp:$port"
adb install -r -g "$apk" >/dev/null || exit 1
# Syntagma square, repeated because a fix is only delivered while someone listens.
(while true; do adb emu geo fix 23.7348 37.9755 >/dev/null 2>&1; sleep 2; done) &
geo=$!
trap 'kill $geo' EXIT

demo() { adb shell am broadcast -a com.android.systemui.demo "$@" >/dev/null; }
statusbar() {
  demo -e command enter
  demo -e command clock -e hhmm 0941
  demo -e command battery -e level 100 -e plugged false
  demo -e command network -e wifi show -e level 4 -e fully true
  demo -e command notifications -e visible false
}

launch() { # screen, or "signin"
  local extras=(--es HTBackendURL "http://127.0.0.1:$port")
  [ "$1" = signin ] || extras+=(--es HTDemoToken "$DEMO_TOKEN" --es HTScreen "$1")
  adb shell am force-stop "$pkg"
  adb shell am start -W -n "$pkg/.MainActivity" "${extras[@]}" | grep -E '^(Status|TotalTime|Error)' | tr '\n' ' '
}

adb logcat -c
# The first launch downloads the stop index and map tiles.
launch home
sleep 30
statusbar

n=0
failed=0
for item in ${SCREENS:-$default}; do
  n=$((n + 1))
  screen="${item##*/}"
  options=",${item%"$screen"}"
  options="${options%/},"
  case "$options" in *,dark,*) night=yes ;; *) night=no ;; esac
  case "$options" in *,el,*) locale=el ;; *) locale=en-US ;; esac
  adb shell am force-stop "$pkg"
  adb shell cmd uimode night "$night" >/dev/null
  adb shell cmd locale set-app-locales "$pkg" --locales "$locale" >/dev/null
  name="$(printf '%02d' $n)-$(echo "$item" | tr ':/,~@' '_____' | LC_ALL=C tr -cd 'A-Za-z0-9_.-')"
  rec=""
  case "$options" in *,video,*) adb shell screenrecord --time-limit 25 /sdcard/rec.mp4 & rec=$! ;; esac
  launch "$screen"
  case "$screen" in *@closed) sleep 16 ;; line:* | pin:* | *@collapsed) sleep 14 ;; *) sleep 11 ;; esac
  adb exec-out screencap -p > "$out/$name.png"
  if [ -n "$rec" ]; then
    wait "$rec"
    adb pull /sdcard/rec.mp4 "$out/$name.mp4" >/dev/null
  fi
  if [ -z "$(adb shell pidof "$pkg")" ]; then
    failed=1
    echo "::error::$item: the app is not running any more"
  fi
  echo "$item → $name.png"
done

adb logcat -d -v time | grep -vE ' [VD]/' > "$out/logcat.txt"
if grep -E 'FATAL EXCEPTION|Fatal signal|ANR in gr\.hypertransit' "$out/logcat.txt"; then failed=1; fi
grep -A25 'FATAL EXCEPTION' "$out/logcat.txt" | head -80
grep -E ' [EW]/(HyperTransit|Mapbox)' "$out/logcat.txt" | cut -c1-300 | sort -k3 | uniq -c -f2 | head -40
exit $failed
