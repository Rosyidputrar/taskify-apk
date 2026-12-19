#!/usr/bin/env bash
# Dipanggil workflow Benchmark di dalam emulator. $1 = semua | frame | profil.
# Kegagalan satu suite tidak menghentikan suite lain; kode keluar akhir = gagal bila ada yang gagal.
set -u
suite="${1:-semua}"
status=0
args=(--console=plain -Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=EMULATOR)

run() {
  ./gradlew :benchmark:connectedBenchmarkAndroidTest "${args[@]}" \
    "-Pandroid.testInstrumentationRunnerArguments.class=$1" || status=1
}

# Diagnosis: pasang & buka aplikasi sekali secara manual (juga mengisi data besar sebelum tes),
# simpan logcat, dump UI, dan tangkapan layar — tes Macrobenchmark sendiri tidak menyimpan logcat.
mkdir -p build/bench-logs
pkg=com.rosyidputrar.taskify.benchmark
apk=$(ls app/build/outputs/apk/benchmark/*.apk | head -1)
adb install -r -t "$apk" > build/bench-logs/install.txt 2>&1
adb shell pm grant $pkg android.permission.POST_NOTIFICATIONS || true
adb logcat -c
adb shell am start -W -n $pkg/com.rosyidputrar.taskify.MainActivity > build/bench-logs/am-start.txt 2>&1
sleep 120
adb logcat -d > build/bench-logs/startup-logcat.txt
adb shell pidof $pkg > build/bench-logs/pid.txt 2>&1 || echo "TIDAK BERJALAN" > build/bench-logs/pid.txt
adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 && adb pull /sdcard/ui.xml build/bench-logs/ui.xml > /dev/null 2>&1
adb exec-out screencap -p > build/bench-logs/startup.png 2>/dev/null || true
adb shell dumpsys activity activities | grep -E "mResumedActivity|topResumedActivity" > build/bench-logs/activity.txt 2>&1 || true

adb shell settings put global window_animation_scale 1
adb shell settings put global transition_animation_scale 1
adb shell settings put global animator_duration_scale 1

if [ "$suite" = "semua" ] || [ "$suite" = "profil" ]; then
  run com.rosyidputrar.taskify.benchmark.BaselineProfileGenerator
fi
if [ "$suite" = "semua" ] || [ "$suite" = "frame" ]; then
  run com.rosyidputrar.taskify.benchmark.FrameBenchmark
fi
adb logcat -d > build/bench-logs/after-tests-logcat.txt || true
exit $status
