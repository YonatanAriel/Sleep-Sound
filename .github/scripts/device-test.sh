#!/usr/bin/env bash
# Runs on the emulator host. Installs the APKs, runs the UI tests, then checks the two cases a
# test inside the app can't: the app process killed overnight, and a phone reboot.
set -u
PKG=com.yonatanariel.sleepsound
RUNNER=$PKG.test/androidx.test.runner.AndroidJUnitRunner
API=$(adb shell getprop ro.build.version.sdk | tr -d '\r')
mkdir -p results
STATUS=0

note() { echo "== $*"; }
notice() { echo "::notice title=API $API::$1 ${2:-}"; }
err() {
  local msg
  msg=$(printf '%s' "${2:-$1}" | head -c 3500 | sed 's/%/%25/g' | awk '{printf "%s%%0A", $0}')
  echo "::error title=API $API: $1::$msg"
  STATUS=1
}
now() { adb shell date +%s | tr -d '\r'; }
uid() { adb shell cmd package list packages -U $PKG | grep -o 'uid:[0-9]*' | head -1 | cut -d: -f2; }
# Epoch second of the app's last "Playing" log line since logcat was cleared, or nothing.
started_at() {
  adb logcat -d -v epoch -s SleepPlayer:I | tr -d '\r' | grep 'Playing, duration' | tail -1 | awk '{print int($1)}'
}
playing() { [ -n "$(adb shell pidof $PKG | tr -d '\r')" ] && service_up; }
app_log() { adb logcat -d -s SleepAlarm SleepPlayer SleepScheduler AndroidRuntime | grep -v 'at android\|at java\|at com.android' | tail -25; }
service_up() { adb shell dumpsys activity services $PKG | grep -q "PlayerService"; }
music_volume() {
  adb shell dumpsys audio | awk '/- STREAM_MUSIC:/{f=1} f&&/Current:/{print; exit}' | tr -d '\r'
}

inst() { # class, log, extra args
  adb shell am instrument -w -r "${@:3}" -e class "$1" $RUNNER > "results/$2" 2>&1
  cat "results/$2"
  if grep -q "^OK (" "results/$2"; then return 0; fi
  err "$1 failed" "$(grep -E 'Error|Exception|expected|Seen|try [0-9]|FAILURES|at com.yonatanariel' "results/$2" | grep -v '^INSTRUMENTATION_STATUS: stack' | head -40)"
  err "$1 crash log" "$(adb logcat -d -b crash | tail -40)"
  return 1
}

tap_stop() {
  adb shell input keyevent KEYCODE_WAKEUP
  adb shell wm dismiss-keyguard
  sleep 1
  adb shell cmd statusbar expand-notifications
  sleep 3
  # uiautomator dump fails while the screen is still animating, so try a few times.
  rm -f "results/ui-$1.xml"
  for _ in $(seq 1 6); do
    adb shell rm -f /sdcard/ui.xml
    adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
    adb pull /sdcard/ui.xml "results/ui-$1.xml" > /dev/null 2>&1 && break
    sleep 2
  done
  [ -f "results/ui-$1.xml" ] || { err "$1: couldn't read the screen" "uiautomator dump failed 6 times"; return 1; }
  # Prefer the Stop button; fall back to the notification itself (also stops it).
  local bounds
  bounds=$(grep -o -i 'text="stop"[^>]*bounds="[^"]*"' "results/ui-$1.xml" | grep -o 'bounds="[^"]*"' | head -1)
  [ -z "$bounds" ] && bounds=$(grep -o 'text="Sleep sound is playing"[^>]*bounds="[^"]*"' "results/ui-$1.xml" | grep -o 'bounds="[^"]*"' | head -1)
  if [ -z "$bounds" ]; then err "$1: notification not found" "$(grep -o 'text="[^"]*"' "results/ui-$1.xml" | head -40)"; return 1; fi
  read -r x1 y1 x2 y2 < <(echo "$bounds" | grep -o '[0-9]*' | tr '\n' ' ')
  adb shell input tap $(( (x1 + x2) / 2 )) $(( (y1 + y2) / 2 ))
  for _ in $(seq 1 20); do
    if ! playing && ! service_up; then note "$1: stopped with one tap"; return 0; fi
    sleep 1
  done
  err "$1: tap didn't stop the sound" "$(adb shell dumpsys activity services $PKG | head -20)"
  return 1
}

# Arms a schedule N minutes ahead, then leaves the app the way a phone does overnight.
arm() {
  inst "$PKG.ArmTest" "arm-$1.log" -e minutes "$2" || return 1
  read -r AT EXPECTED BASE < <(grep -m1 -o 'INSTRUMENTATION_STATUS: armed=.*' "results/arm-$1.log" | cut -d= -f2 | tr -d '\r')
  if [ -z "${AT:-}" ]; then err "$1: arming didn't report a time" "$(tail -20 "results/arm-$1.log")"; return 1; fi
  # am instrument force-stops the app, which clears alarms; opening the app sets them again.
  adb shell am start -W -n $PKG/.MainActivity > /dev/null
  sleep 3
  adb shell input keyevent KEYCODE_HOME
  sleep 2
  adb shell dumpsys alarm | grep -B2 -A8 "$PKG" | head -30 > "results/alarm-$1.txt"
  if ! grep -q "$PKG" "results/alarm-$1.txt"; then err "$1: no alarm set" "$(cat "results/alarm-$1.txt")"; return 1; fi
  adb logcat -c
  note "$1: armed for $AT (expect volume index $EXPECTED)"
}

wait_fire() {
  local deadline=$(( AT / 1000 + 90 )) t
  while [ "$(now)" -lt "$deadline" ]; do
    t=$(started_at)
    if [ -n "$t" ]; then
      notice "$1: started $(( t - AT / 1000 )) s after the scheduled time"
      if [ $(( t - AT / 1000 )) -gt 45 ]; then err "$1: started late" "late by $(( t - AT / 1000 )) s"; fi
      local vol; vol=$(music_volume)
      note "$1: media volume: $vol"
      if ! echo "$vol" | grep -qE "\): $EXPECTED(,|$)"; then err "$1: wrong volume" "expected index $EXPECTED, got: $vol"; fi
      return 0
    fi
    sleep 3
  done
  err "$1: sound never started" "app log: $(app_log)
alarms: $(adb shell dumpsys alarm | grep -B1 -A6 "$PKG" | head -24)"
  return 1
}

doze() {
  adb shell dumpsys deviceidle enable deep > /dev/null
  adb shell dumpsys battery unplug
  for _ in $(seq 1 10); do
    adb shell input keyevent KEYCODE_SLEEP
    sleep 2
    out=$(adb shell dumpsys deviceidle force-idle deep | tr -d '\r')
    st=$(adb shell dumpsys deviceidle get deep | tr -d '\r')
    case "$st" in IDLE|IDLE_MAINTENANCE) notice "$1: deep Doze $st"; return 0 ;; esac
  done
  notice "$1: deep Doze not reached" "force-idle said: $out / $(adb shell dumpsys deviceidle | grep -E 'mDeepEnabled|mForceIdle|mScreenOn|mCharging|mState=' | tr -d '\r' | tr '\n' ' ')"
}

note "API $API: install"
# Install without -g so the app's own permission request is tested.
adb uninstall $PKG > /dev/null 2>&1
adb install apk/sleep-sound.apk
adb install -r apk/tests.apk
APP_UID=$(uid)
note "app uid $APP_UID"

adb push fan_9h.mp3 /sdcard/Download/fan_9h.mp3
adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/fan_9h.mp3 > /dev/null
adb shell content call --uri content://media --method scan_volume --arg external_primary > /dev/null 2>&1 || true
sleep 5
adb logcat -c

# A slow emulator sometimes shows "Pixel Launcher isn't responding"; let it settle first.
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
sleep 20
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null 2>&1 || true

# Real phones leave deep Doze about an hour before an alarm-clock alarm, so Doze can't be
# forced with one due in two minutes. Shrink that window so the tests can reach deep Doze.
# No animations: faster, and uiautomator can read the screen sooner.
for a in window_animation_scale transition_animation_scale animator_duration_scale; do
  adb shell settings put global $a 0
done
adb shell settings put global device_idle_constants min_time_to_alarm=10000 > /dev/null 2>&1 || true
adb shell device_config set_sync_disabled_for_tests persistent > /dev/null 2>&1 || true
adb shell device_config put device_idle min_time_to_alarm 10000 > /dev/null 2>&1 || true

note "UI and in-app tests"
inst "$PKG.E2eTest" e2e.log
grep -o 'INSTRUMENTATION_STATUS: note=.*' results/e2e.log | cut -d= -f2- | tr -d '\r' | while read -r line; do
  [ -n "$line" ] && notice "$line"
done

# The scenarios below only need a chosen file, so they run even if a UI test failed.
if true; then
  note "Scenario: app killed, screen off, deep Doze, rare standby bucket"
  if arm killed 2; then
    adb shell am kill $PKG
    sleep 2
    note "process after kill: '$(adb shell pidof $PKG | tr -d '\r')'"
    adb shell am set-standby-bucket $PKG rare
    doze killed
    wait_fire killed && tap_stop killed
    adb shell dumpsys deviceidle unforce
    adb shell dumpsys battery reset
    adb shell am set-standby-bucket $PKG active
  fi
fi

if true; then
  note "Scenario: phone reboots before the alarm"
  if arm reboot 4; then
    adb reboot
    timeout 300 adb wait-for-device || err "reboot: device didn't come back" "waited 5 minutes"
    for _ in $(seq 1 180); do
      [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] && break
      sleep 2
    done
    note "booted at $(now), alarm due $(( AT / 1000 ))"
    sleep 15
    adb shell input keyevent 82
    adb shell wm dismiss-keyguard
    # The app re-arms on BOOT_COMPLETED, which a slow emulator can deliver a minute after boot.
    for _ in $(seq 1 30); do
      adb shell dumpsys alarm | grep -B2 -A8 "$PKG" | head -30 > results/alarm-after-reboot.txt
      grep -q "$PKG" results/alarm-after-reboot.txt && break
      sleep 3
    done
    if grep -q "$PKG" results/alarm-after-reboot.txt; then note "alarm is back after reboot"; else err "reboot: alarm lost" "$(adb logcat -d -s SleepAlarm SleepScheduler | tail -20)"; fi
    adb shell input keyevent KEYCODE_SLEEP
    if [ "$(now)" -ge $(( AT / 1000 - 5 )) ]; then
      err "reboot: took too long" "boot finished after the alarm time; rerun"
    else
      wait_fire reboot && tap_stop reboot
    fi
  fi
fi

adb logcat -d -s SleepAlarm SleepPlayer SleepScheduler AndroidRuntime > results/logcat.txt || true
adb pull /sdcard/Android/data/$PKG/files/shots results/shots > /dev/null 2>&1 || true
if [ $STATUS -eq 0 ]; then
  echo "::notice title=API $API passed::$(grep '^OK (' results/e2e.log) + killed-app and reboot scenarios"
fi
exit $STATUS
