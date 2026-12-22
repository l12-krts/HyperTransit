#!/usr/bin/env bash
# Opens the app's screens in a running emulator and saves a screenshot of each.
# Usage: DEMO_TOKEN=… android/scripts/ci-screens.sh <app-screens.apk> <output dir>
#
# SCREENS: space-separated names of AppModel.openScreenshotRoute(). Options go in front, joined by
# commas: "dark/home", "el/line:oasa:314", "dark,el/panel"; "video/pin:37.98,23.73" also records it.
# PART: pages, lines, looks or touch runs a quarter of the default set, so CI can run them side by side.
set -uo pipefail
apk="$1"
out="$2"
pkg=gr.hypertransit.app
port="${BACKEND_PORT:-3000}"
part="${PART:-all}"
pages="signin home panel lines station:stasy:συνταγμα-metro stop:oasa:10361 indoor:stasy:συνταγμα-metro
  plan alerts profile whitelist about search:syntagma"
lines="line:oasa:040 line:oasa:314 line:oasa:314~1@collapsed line:stasy:M3@collapsed line:oasa:040@closed video/pin:37.9782,23.7338"
looks="dark/home dark/panel dark/line:oasa:314 dark/station:stasy:συνταγμα-metro el/panel el/profile el/line:oasa:314 dark,el/plan"
case "$part" in
  pages) default="$pages" ;;
  lines) default="$lines" ;;
  looks) default="$looks" ;;
  touch) default="" ;;
  *) default="$pages $lines $looks" ;;
esac
# Screens picked by hand are taken once, not once per part.
if [ -n "${SCREENS:-}" ] && [[ "$part" != all && "$part" != pages ]]; then exit 0; fi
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
  local extras=(--es HTBackendURL "http://127.0.0.1:$port" --es HTMapLight "${light:-day}")
  [ "$1" = signin ] || extras+=(--es HTDemoToken "$DEMO_TOKEN" --es HTScreen "$1")
  adb shell am force-stop "$pkg"
  adb shell am start -W -n "$pkg/.MainActivity" "${extras[@]}" | grep -E '^(Status|TotalTime|Error)' | tr '\n' ' '
}

adb logcat -c
# The first launch downloads the stop index and map tiles.
launch home
sleep 30
adb exec-out screencap -p > "$out/00-first-launch.png"
statusbar

n=0
failed=0
for item in ${SCREENS:-$default}; do
  n=$((n + 1))
  screen="${item##*/}"
  options=",${item%"$screen"}"
  options="${options%/},"
  case "$options" in *,dark,*) night=yes ;; *) night=no ;; esac
  [ "$night" = yes ] && light=auto || light=day
  case "$options" in *,el,*) locale=el ;; *) locale=en-US ;; esac
  adb shell am force-stop "$pkg"
  adb shell cmd uimode night "$night" >/dev/null
  adb shell cmd locale set-app-locales "$pkg" --locales "$locale" >/dev/null
  name="$(printf '%02d' $n)-$(echo "$item" | tr ':/,~@' '_____' | LC_ALL=C tr -cd 'A-Za-z0-9_.-')"
  rec=""
  case "$options" in *,video,*) adb shell screenrecord --time-limit 25 /sdcard/rec.mp4 & rec=$! ;; esac
  launch "$screen"
  case "$screen" in *@closed) sleep 24 ;; line:* | pin:* | *@collapsed) sleep 14 ;; *) sleep 11 ;; esac
  adb exec-out screencap -p > "$out/$name.png"
  if [ "$screen" = home ]; then # TEMPORARY
    for i in 1 2 3; do sleep 12; adb exec-out screencap -p > "$out/$name-later$i.png"; done
    adb shell top -b -n 1 -m 8 | tail -9
  fi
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

# A walk through the app by touch, on video: the sheet's three heights, scrolling, a page and back,
# a long press on the map, the Lines window, and the system's back gesture out of each.
if [ -z "${SCREENS:-}" ] && [[ "$part" == all || "$part" == touch ]]; then
  adb shell am force-stop "$pkg"
  light=day
  adb shell cmd uimode night no >/dev/null
  adb shell cmd locale set-app-locales "$pkg" --locales en-US >/dev/null
  adb shell screenrecord --time-limit 75 /sdcard/tour.mp4 & rec=$!
  launch home
  sleep 14
  t=0
  step() { # name, then an "input" command
    t=$((t + 1))
    adb shell input "${@:2}"
    sleep 2.5
    adb exec-out screencap -p > "$out/tour-$(printf '%02d' $t)-$1.png"
  }
  step drag-to-medium swipe 402 1610 402 1000 250
  step drag-to-large swipe 402 1000 402 300 250
  step scrolled swipe 402 1400 402 700 300
  step back-to-pill keyevent BACK
  step long-press-pin swipe 402 700 402 700 900
  step pin-back keyevent BACK
  step pin-pill swipe 402 1000 402 1650 250
  step lines-window tap 80 164
  step line-from-window tap 300 590
  step line-back keyevent BACK
  wait "$rec"
  adb pull /sdcard/tour.mp4 "$out/tour.mp4" >/dev/null

  # A trip from Syntagma to Piraeus, followed as an ongoing notification.
  tap_text() { # a text on screen, or the beginning of one
    local xy
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
    xy="$(adb exec-out cat /sdcard/ui.xml | python3 -c '
import re, sys
want = sys.argv[1]
for text, a, b, c, d in re.findall(r"text=\"([^\"]*)\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", sys.stdin.read()):
    if text.startswith(want):
        print((int(a) + int(c)) // 2, (int(b) + int(d)) // 2)
        break
' "$1")"
    if [ -z "$xy" ]; then
      failed=1
      echo "::error::tour: \"$1\" is not on the screen"
      return
    fi
    # shellcheck disable=SC2086
    adb shell input tap $xy
  }
  snap() { adb exec-out screencap -p > "$out/$1.png"; }
  adb shell am force-stop "$pkg"
  launch pin:37.9420,23.6465
  sleep 14
  tap_text Directions
  sleep 10
  adb shell input swipe 402 1000 402 300 250 # the routes are under the form
  sleep 4
  snap trip-1-routes
  tap_text Leaves
  sleep 4
  snap trip-2-itinerary
  tap_text Start
  sleep 5
  snap trip-3-started
  adb shell cmd statusbar expand-notifications
  sleep 3
  snap trip-4-notification
  adb shell cmd statusbar collapse
  adb shell input keyevent HOME
  sleep 3
  snap trip-5-home
  if [ -z "$(adb shell pidof "$pkg")" ]; then
    failed=1
    echo "::error::the app stopped during the tour"
  fi
fi

adb logcat -d -v time | grep -vE ' [VD]/' > "$out/logcat.txt"
if grep -E 'FATAL EXCEPTION|Fatal signal|ANR in gr\.hypertransit' "$out/logcat.txt"; then failed=1; fi
grep -A25 'FATAL EXCEPTION' "$out/logcat.txt" | head -80
grep -E ' [EW]/(HyperTransit|Mapbox)' "$out/logcat.txt" | cut -c1-300 | sort -k3 | uniq -c -f2 | head -40
exit $failed
