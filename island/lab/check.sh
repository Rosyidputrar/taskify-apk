#!/bin/bash
# Dipakai workflow Island Lab: pasang, jalankan semua tes, ambil gambar. Emulator bukan Xiaomi, jadi island-nya sendiri tidak teruji.
set -u
P=id.rosyid.islandlab; O=build/island-lab; mkdir -p $O
shot() { adb exec-out screencap -p > "$O/$1.png"; }
go() { adb shell am start -n $P/.MainActivity --es perintah "$1" --ei test "$2" > /dev/null; sleep 2; }
panel() { adb shell cmd statusbar expand-notifications; sleep 3; }
adb install -r island/lab/build/island-lab.apk; adb shell pm grant $P android.permission.POST_NOTIFICATIONS; adb logcat -c
adb shell cmd uimode night no; adb shell am start -W -n $P/.MainActivity; sleep 4; shot 01-pratinjau
bad=0
adb shell input swipe 540 1800 540 300 200; sleep 2; shot 02-daftar
for n in 1 2 3 4 5 6 7; do
  go start $n; sleep 1; [ $n = 5 ] && adb shell cmd uimode night yes
  adb shell dumpsys activity services $P | grep -q "isForeground=true" && echo "tes $n: layanan jalan" || { echo "GAGAL: tes $n tidak jalan"; bad=1; }
  if [ $n = 1 ]; then panel; shot 03-panel; adb shell input swipe 540 500 540 1100 400; sleep 2; shot 04-panel-dibuka; adb shell cmd statusbar collapse; go toggle 1; panel; shot 05-jeda; adb shell cmd statusbar collapse; go toggle 1; go next 1; panel; shot 06-istirahat; adb shell cmd statusbar collapse; fi
done
go stop 1; sleep 1; adb shell dumpsys activity services $P | grep -q "isForeground=true" && { echo "GAGAL: layanan tidak berhenti"; bad=1; }
adb logcat -d > $O/logcat.txt
grep -E "FATAL EXCEPTION|RemoteServiceException|Bad notification" $O/logcat.txt && bad=1
[ $bad = 0 ] && echo LULUS; exit $bad
