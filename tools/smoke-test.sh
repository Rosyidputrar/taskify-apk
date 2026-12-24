#!/usr/bin/env bash
# Uji asap APK (terutama build RILIS ber-R8): pasang ke emulator/HP yang terhubung, buka lewat
# beberapa pintu masuk, lalu pastikan prosesnya masih hidup dan tidak ada FATAL EXCEPTION.
#
#   tools/smoke-test.sh app/build/outputs/apk/release/app-release.apk [com.rosyidputrar.taskify]
#
# Log lengkap disimpan di build/smoke/logcat.txt.
set -euo pipefail

APK="${1:?path APK}"
PKG="${2:-com.rosyidputrar.taskify}"
ADB="${ADB:-adb}"
OUT="build/smoke"
mkdir -p "$OUT"

# Layanan Google Play di emulator sesekali memulai ulang dirinya, dan Android ikut mematikan aplikasi yang
# sedang memakai penyedia font-nya. Hanya baris log persis ini yang dianggap gangguan emulator.
killed_with_play_services() {
  grep -qE "ActivityManager: Killing [0-9]+:$PKG/.*depends on provider com\.google\.android\.gms/.* in dying proc" "$OUT/logcat.txt"
}

fail() {
  echo "SMOKE GAGAL: $*" >&2
  "$ADB" logcat -d > "$OUT/logcat.txt" || true
  if [ -z "${SMOKE_ULANG:-}" ] && killed_with_play_services && ! crashed; then
    echo "Taskify dimatikan Android karena layanan Google Play di emulator mati, bukan crash. Seluruh uji diulang sekali." >&2
    cp "$OUT/logcat.txt" "$OUT/logcat-percobaan-1.txt" || true
    SMOKE_ULANG=1 exec bash "$0" "$APK" "$PKG"
  fi
  grep -n -A30 "FATAL EXCEPTION" "$OUT/logcat.txt" | head -80 >&2 || true
  exit 1
}

# Dump hierarki UI ke $OUT/ui.xml. Diulang: di emulator lambat `uiautomator dump` sesekali gagal
# ("could not get idle state") walau aplikasi sehat — itu bukan crash aplikasi.
dump_ui() {
  local what="$1" i
  for i in 1 2 3; do
    if "$ADB" shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 \
      && "$ADB" pull /sdcard/ui.xml "$OUT/ui.xml" > /dev/null 2>&1; then
      return 0
    fi
    sleep 2
  done
  fail "uiautomator dump gagal 3x ($what)"
}

alive() { "$ADB" shell pidof "$PKG" > /dev/null 2>&1; }

crashed() {
  "$ADB" logcat -d -b crash 2>/dev/null | grep -q "Process: $PKG" && return 0
  "$ADB" logcat -d 2>/dev/null | grep -A3 "FATAL EXCEPTION" | grep -q "Process: $PKG"
}

# Tunggu sampai proses sempat jalan, lalu pastikan tidak crash selama [detik].
settle() {
  local seconds="$1" what="$2"
  sleep "$seconds"
  crashed && fail "crash setelah $what"
  alive || fail "proses mati setelah $what"
  echo "ok: $what"
}

"$ADB" wait-for-device
"$ADB" uninstall "$PKG" > /dev/null 2>&1 || true
"$ADB" install -r "$APK" > /dev/null || fail "pasang APK"
"$ADB" logcat -c || true
# Tanpa dialog izin notifikasi yang menutupi layar.
"$ADB" shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS > /dev/null 2>&1 || true

"$ADB" shell am start -W -n "$PKG/com.rosyidputrar.taskify.MainActivity" > /dev/null || fail "membuka MainActivity"
settle 20 "cold start"

# Shortcut launcher (aksi intent sungguhan dari shortcuts.xml).
for action in CAPTURE SEARCH CALENDAR; do
  "$ADB" shell am start -W -a "com.rosyidputrar.taskify.action.$action" -n "$PKG/com.rosyidputrar.taskify.MainActivity" > /dev/null || fail "shortcut $action"
  settle 4 "shortcut $action"
done

# Bagikan teks ke Taskify (share target).
"$ADB" shell am start -W -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "uji asap" -n "$PKG/com.rosyidputrar.taskify.MainActivity" > /dev/null || fail "bagikan teks"
settle 4 "bagikan teks"

# Ke latar lalu kembali (kunci PIN, sesi Sandi, layanan latar).
"$ADB" shell input keyevent KEYCODE_HOME
sleep 3
"$ADB" shell am start -W -n "$PKG/com.rosyidputrar.taskify.MainActivity" > /dev/null || fail "kembali dari latar"
settle 4 "kembali dari latar"

# Ketuk simpul UI yang teks / content-desc-nya sama dengan $1 (uiautomator dump + python3).
# Dipakai untuk membuka layar lewat dok/daftar, tanpa koordinat hardcode.
tap_text() {
  local want="$1" what="$2"
  dump_ui "$what"
  local xy
  xy=$(python3 - "$OUT/ui.xml" "$want" <<'PY'
import re, sys, xml.etree.ElementTree as ET
want = sys.argv[2]
root = ET.parse(sys.argv[1]).getroot()
parent = {c: p for p in root.iter() for c in p}
for node in root.iter("node"):
    if node.get("text") == want or node.get("content-desc") == want:
        # Naik sampai simpul yang bisa diketuk (label dok/baris daftar sendiri tidak klikabel).
        n = node
        while n is not None and n.get("clickable") != "true":
            n = parent.get(n)
        if n is None:
            continue
        m = re.findall(r"\d+", n.get("bounds", ""))
        if len(m) == 4:
            print((int(m[0]) + int(m[2])) // 2, (int(m[1]) + int(m[3])) // 2)
            break
PY
)
  [ -n "$xy" ] || fail "\"$want\" tidak ditemukan di layar ($what)"
  "$ADB" shell input tap $xy > /dev/null || fail "ketuk \"$want\" ($what)"
}

# Layar Asisten AI (R8): Ruang → Asisten AI. Instalasi baru belum punya percakapan, jadi
# yang dibuktikan di sini: layar daftar Asisten AI terbuka tanpa crash di APK R8
# (aturan keep markdown/highlights ikut teruji lewat pembukaan layar). Render satu jawaban
# markdown panjang di R8 masih butuh percakapan berisi — dicatat di status area E.
#
# APK uji asap dibangun TANPA secret (alamat server kosong) → aplikasi berhenti di layar
# "Server belum diatur" (atau layar Masuk bila server diisi tapi belum masuk akun), dan dok
# (Ruang) belum ada. Langkah ini hanya jalan bila shell tampil; di dua layar gerbang itu
# dilewati dengan catatan (bukan lulus palsu: layar lain yang tak dikenal tetap GAGAL).
screen_has() {
  dump_ui "cek layar"
  python3 - "$OUT/ui.xml" "$@" <<'PY'
import sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
nodes = list(root.iter("node"))
texts = [t for n in nodes for t in (n.get("text") or "", n.get("content-desc") or "") if t]
mode = sys.argv[2]
if mode == "shell":
    ok = "Ruang" in texts
elif mode == "config":
    ok = "Server belum diatur" in texts
else:
    # Layar Masuk: label kolom Compose bisa tergabung ke EditText & tombol "Masuk" bisa di luar
    # layar kecil — cukup salah satu penanda yang pasti ada di layar itu.
    ok = any(t == "Masuk" or t.startswith("Masuk untuk menyinkronkan") or t in ("Tampilkan password", "Sembunyikan password") for t in texts) \
        or any(n.get("password") == "true" for n in nodes)
if not ok:
    print("teks terlihat: " + " | ".join(texts[:40]), file=sys.stderr)
sys.exit(0 if ok else 1)
PY
}
if screen_has shell; then
  tap_text "Ruang" "buka Ruang"
  settle 4 "Ruang"
  tap_text "Asisten AI" "buka Asisten AI"
  settle 5 "layar Asisten AI"
  "$ADB" exec-out screencap -p > "$OUT/ai.png" 2>/dev/null || true
  echo "ok: layar Asisten AI terbuka"
elif screen_has config; then
  "$ADB" exec-out screencap -p > "$OUT/config-missing.png" 2>/dev/null || true
  echo "lewati: layar Asisten AI butuh server & akun — APK uji tanpa secret (layar \"Server belum diatur\" tampil tanpa crash)"
elif screen_has login; then
  "$ADB" exec-out screencap -p > "$OUT/login.png" 2>/dev/null || true
  echo "lewati: layar Asisten AI butuh akun — APK uji belum masuk (layar Masuk tampil tanpa crash)"
else
  "$ADB" exec-out screencap -p > "$OUT/unknown.png" 2>/dev/null || true
  fail "layar tak dikenal: bukan shell (Ruang) dan bukan layar Masuk"
fi

# Putar layar (Activity dibuat ulang).
"$ADB" shell settings put system accelerometer_rotation 0 > /dev/null 2>&1 || true
"$ADB" shell settings put system user_rotation 1 > /dev/null 2>&1 || true
settle 5 "putar layar"
"$ADB" shell settings put system user_rotation 0 > /dev/null 2>&1 || true

"$ADB" logcat -d > "$OUT/logcat.txt" || true
"$ADB" exec-out screencap -p > "$OUT/akhir.png" 2>/dev/null || true
echo "SMOKE LULUS: $PKG tetap berjalan tanpa crash."
