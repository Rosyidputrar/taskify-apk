#!/usr/bin/env bash
# Dipanggil workflow Benchmark di dalam emulator.
#   $1 = semua | frame | profil
#   $2 = commit pembanding (kode app/core/feature SEBELUM perbaikan); kosong = tanpa pembanding.
# Kedua varian diukur BERURUTAN di emulator yang sama (perbandingan adil: perangkat, suhu, dan
# data benchmark yang sama — pemasangan ulang APK mempertahankan data aplikasi).
set -u
suite="${1:-semua}"
baseline="${2:-}"
status=0
pkg=com.rosyidputrar.taskify.benchmark
args=(--console=plain -Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=EMULATOR)
infra_files=(
  app/src/main/kotlin/com/rosyidputrar/taskify/MainActivity.kt
  feature/attachments/src/main/kotlin/com/rosyidputrar/taskify/feature/attachments/AttachmentsSection.kt
  app/build.gradle.kts
  app/benchmark-rules.pro
)
out=build/bench-results
mkdir -p "$out" build/bench-logs

adb shell settings put global window_animation_scale 1
adb shell settings put global transition_animation_scale 1
adb shell settings put global animator_duration_scale 1

run_class() { # $1 = kelas uji, $2 = nama varian
  ./gradlew :benchmark:connectedBenchmarkAndroidTest "${args[@]}" \
    "-Pandroid.testInstrumentationRunnerArguments.class=$1" || status=1
  mkdir -p "$out/$2"
  cp -r benchmark/build/outputs/connected_android_test_additional_output "$out/$2/" 2>/dev/null || true
  cp -r benchmark/build/outputs/androidTest-results "$out/$2/" 2>/dev/null || true
  rm -rf benchmark/build/outputs/connected_android_test_additional_output
}

use_baseline() {
  git diff --name-only --diff-filter=A "$baseline" HEAD -- app core feature | xargs -r rm -f
  git checkout "$baseline" -- app core feature
  # Perbaikan INFRASTRUKTUR benchmark (bukan performa) dari HEAD, agar build benchmark berjalan.
  git checkout HEAD -- "${infra_files[@]}"
}

use_head() {
  git checkout HEAD -- app core feature
}

# Diagnosis pembukaan pertama (juga mengisi data besar sekali, dipakai kedua varian).
./gradlew :app:installBenchmark --console=plain > build/bench-logs/install.txt 2>&1 || true
adb shell pm grant $pkg android.permission.POST_NOTIFICATIONS || true
adb logcat -c
adb shell am start -W -n $pkg/com.rosyidputrar.taskify.MainActivity > build/bench-logs/am-start.txt 2>&1
sleep 120
adb logcat -d > build/bench-logs/startup-logcat.txt
adb exec-out screencap -p > build/bench-logs/startup.png 2>/dev/null || true

if [ "$suite" = "semua" ] || [ "$suite" = "frame" ]; then
  if [ -n "$baseline" ]; then
    use_baseline
    run_class com.rosyidputrar.taskify.benchmark.FrameBenchmark sebelum
    use_head
  fi
  run_class com.rosyidputrar.taskify.benchmark.FrameBenchmark sesudah
fi
if [ "$suite" = "semua" ] || [ "$suite" = "profil" ]; then
  run_class com.rosyidputrar.taskify.benchmark.BaselineProfileGenerator profil
fi
adb logcat -d > build/bench-logs/after-tests-logcat.txt || true
exit $status
