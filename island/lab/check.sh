#!/bin/bash
# Dipakai workflow Island Lab: pasang, jalankan semua tes, ambil gambar. Emulator bukan Xiaomi, jadi island-nya sendiri tidak teruji.
set -u
P=id.rosyid.islandlab; O=build/island-lab; mkdir -p $O
shot() { adb exec-out screencap -p > "$O/$1.png"; }
ui() { adb shell uiautomator dump /sdcard/u.xml > /dev/null 2>&1; adb shell cat /sdcard/u.xml; }
tap() { local b; b=$(ui | grep -oE "text=\"$1\"[^>]*bounds=\"[^\"]*\"" | head -1 | grep -oE '[0-9]+' | tail -4 | tr '\n' ' '); [ -n "$b" ] || return 1; set -- $b; adb shell input tap $((($1+$3)/2)) $((($2+$4)/2)); }
adb install -r island/lab/build/island-lab.apk; adb shell pm grant $P android.permission.POST_NOTIFICATIONS; adb logcat -c
adb shell cmd uimode night no; adb shell am start -W -n $P/.MainActivity; sleep 4; shot 01-pratinjau
bad=0
for n in 1 2 3 4 5 6 7; do
  adb shell am start -n $P/.MainActivity > /dev/null; sleep 1; ok=
  for i in $(seq 1 14); do if tap "Jalankan tes $n"; then ok=1; break; fi; adb shell input swipe 540 1700 540 1000 250; sleep 1; done
  [ -n "$ok" ] || { echo "GAGAL: tombol tes $n tidak ketemu"; bad=1; }
  sleep 3; [ $n = 1 ] && shot 02-daftar
  adb shell dumpsys activity services $P | grep -q "isForeground=true" && echo "tes $n: layanan jalan" || { echo "GAGAL: tes $n tidak jalan"; bad=1; }
  if [ $n = 1 ]; then adb shell cmd statusbar expand-notifications; sleep 3; shot 03-panel; adb shell input swipe 540 500 540 1100 400; sleep 2; shot 04-panel-dibuka; sleep 1; shot 05-panel-lagi; tap "Jeda" && sleep 2; shot 06-jeda; tap "Lanjut" && sleep 2; tap "Lewati" && sleep 2; shot 07-istirahat; adb shell cmd statusbar collapse; sleep 1; fi
done
adb logcat -d > $O/logcat.txt
grep -E "FATAL EXCEPTION|RemoteServiceException|Bad notification" $O/logcat.txt && bad=1
[ $bad = 0 ] && echo LULUS; exit $bad
