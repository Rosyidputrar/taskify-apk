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

adb shell settings put global window_animation_scale 1
adb shell settings put global transition_animation_scale 1
adb shell settings put global animator_duration_scale 1

if [ "$suite" = "semua" ] || [ "$suite" = "profil" ]; then
  run com.rosyidputrar.taskify.benchmark.BaselineProfileGenerator
fi
if [ "$suite" = "semua" ] || [ "$suite" = "frame" ]; then
  run com.rosyidputrar.taskify.benchmark.FrameBenchmark
fi
exit $status
