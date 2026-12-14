#!/usr/bin/env bash
# Ukur cold-start Taskify di emulator/perangkat yang terpasang.
#
# Pemakaian:
#   tools/startup-timing.sh                     # 5 putaran, paket debug
#   RUNS=10 tools/startup-timing.sh             # 10 putaran
#   tools/startup-timing.sh <package> <activity>
#
# Prasyarat: adb tersedia, APK debug sudah terpasang, layar perangkat terbuka.
# Hasil tiap putaran dicetak (TotalTime/WaitTime dari `am start -W`) lalu ringkasannya.
set -euo pipefail

PKG="${1:-com.rosyidputrar.taskify.debug}"
ACTIVITY="${2:-com.rosyidputrar.taskify.MainActivity}"
RUNS="${RUNS:-5}"

command -v adb >/dev/null || { echo "adb tidak ditemukan di PATH" >&2; exit 1; }

echo "Cold-start $PKG/$ACTIVITY — $RUNS putaran"
totals=()
for i in $(seq 1 "$RUNS"); do
  adb shell am force-stop "$PKG" >/dev/null
  sleep 1
  out="$(adb shell am start -W -n "$PKG/$ACTIVITY")"
  total="$(printf '%s\n' "$out" | awk -F': ' '/^TotalTime:/ {print $2; exit}')"
  wait_time="$(printf '%s\n' "$out" | awk -F': ' '/^WaitTime:/ {print $2; exit}')"
  echo "putaran $i: TotalTime=${total:-?} ms, WaitTime=${wait_time:-?} ms"
  [ -n "${total:-}" ] && totals+=("$total")
done

if [ "${#totals[@]}" -gt 0 ]; then
  printf '%s\n' "${totals[@]}" | awk '
    { sum += $1; n += 1; if (n == 1 || $1 < min) min = $1; if ($1 > max) max = $1 }
    END { printf "ringkasan: min=%d ms, rata-rata=%.1f ms, maks=%d ms (n=%d)\n", min, sum / n, max, n }
  '
fi
