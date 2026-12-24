#!/usr/bin/env python3
"""Uji widget di layar utama sungguhan (emulator, build `benchmark` berisi data contoh, tanpa server).

Memasang widget dari Pengaturan › Widget, lalu memeriksa isi, ketukan, dan pemilihnya. Hasil: build/widget-test/.
"""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

PKG = "com.rosyidputrar.taskify.benchmark"
APP = "com.rosyidputrar.taskify"
OUT = Path("build/widget-test")
OUT.mkdir(parents=True, exist_ok=True)
shots = 0


def adb(*args, check=True):
    return subprocess.run(["adb", *args], check=check, capture_output=True, text=True, timeout=120).stdout


def shot(name):
    global shots
    shots += 1
    (OUT / f"{shots:02d}-{name}.png").write_bytes(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=60).stdout)


def nodes():
    for _ in range(4):
        adb("shell", "uiautomator", "dump", "/sdcard/ui.xml", check=False)
        raw = adb("shell", "cat", "/sdcard/ui.xml", check=False)
        if raw.strip().startswith("<?xml"):
            out = []
            for n in ET.fromstring(raw).iter("node"):
                x1, y1, x2, y2 = map(int, re.findall(r"-?\d+", n.get("bounds")))
                out.append((n.get("text") or "", n.get("content-desc") or "", ((x1 + x2) // 2, (y1 + y2) // 2), n.get("package")))
            return out
        time.sleep(1.5)
    return []


def find(pattern, items=None):
    rx = re.compile(pattern)
    return next((n for n in (items if items is not None else nodes()) if rx.search(n[0]) or rx.search(n[1])), None)


def wait(pattern, seconds=25):
    end = time.time() + seconds
    while time.time() < end:
        n = find(pattern)
        if n:
            return n
        time.sleep(1)
    return None


def fail(message):
    shot("gagal")
    (OUT / "logcat.txt").write_text(adb("logcat", "-d", check=False))
    print("GAGAL:", message, "\nTerlihat:", [n[0] or n[1] for n in nodes() if n[0] or n[1]])
    sys.exit(1)


def tap(pattern, seconds=25):
    n = wait(pattern, seconds) or fail(f"tidak ada {pattern}")
    adb("shell", "input", "tap", str(n[2][0]), str(n[2][1]))
    time.sleep(1.5)


W, H = map(int, re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size"))[-1])


def swipe(x1, y1, x2, y2):
    adb("shell", "input", "swipe", *(str(int(v)) for v in (x1 * W, y1 * H, x2 * W, y2 * H)), "350")
    time.sleep(1.2)


def scroll_to(pattern, tries=30):
    for _ in range(tries):
        n = find(pattern)
        if n and H * 0.12 < n[2][1] < H * 0.85:
            return
        swipe(0.5, 0.7, 0.5, 0.4)
    fail(f"tidak ketemu saat menggulir: {pattern}")


def pin(label, choice=None):
    scroll_to(f"^Pasang {label}$")
    tap(f"^Pasang {label}$")
    if choice:
        tap(choice)
    tap(r"(?i)^add (to home screen|automatically)$")
    print("dipasang:", label)


def home_pages():
    """Isi semua halaman layar utama."""
    adb("shell", "input", "keyevent", "HOME")
    time.sleep(1.5)
    adb("shell", "input", "keyevent", "HOME")
    time.sleep(2)
    pages = []
    for i in range(6):
        pages.append(nodes())
        shot(f"layar-utama-{i + 1}")
        swipe(0.9, 0.55, 0.1, 0.55)
        if pages[-1] == nodes():
            break
    return pages


def show(pattern, seconds=20):
    """Pindah ke halaman layar utama yang memuat pola ini."""
    end = time.time() + seconds
    while time.time() < end:
        adb("shell", "input", "keyevent", "HOME")
        time.sleep(1.5)
        for _ in range(6):
            if find(pattern):
                return
            swipe(0.9, 0.55, 0.1, 0.55)
    fail(f"tidak ada di layar utama: {pattern}")


adb("install", "-r", sys.argv[1])
adb("shell", "pm", "grant", PKG, "android.permission.POST_NOTIFICATIONS", check=False)
adb("logcat", "-c")
adb("shell", "am", "start", "-n", f"{PKG}/{APP}.MainActivity")
time.sleep(60)  # data contoh diisi sekali
adb("shell", "am", "start", "-n", f"{PKG}/{APP}.MainActivity", "-a", f"{APP}.action.OPEN_MODULE", "--es", "module", "Settings")
wait("^Pengaturan$", 60) or fail("Pengaturan tidak terbuka")
scroll_to("^Kelola widget$")
tap("^Kelola widget$")
wait("Taskify di layar utama HP") or fail("halaman Widget tidak terbuka")
shot("halaman-widget")
pin("Hari ini")
pin("Fokus")
pin("Satu kebiasaan", "^Minum air$")
pin("Keuangan", "^Semua pengeluaran$")
pin("Catatan", "^Catatan 3$")
time.sleep(12)
seen = [t for page in home_pages() for n in page for t in n[:2] if t]
print("Isi layar utama:", seen)
for what, pattern in {"tugas": "^Selesaikan ", "fokus": "^Mulai fokus$", "kebiasaan": "^Minum air$", "keuangan": "anggaran$", "catatan": "^Catatan 3$"}.items():
    any(re.search(pattern, t) for t in seen) or fail(f"widget {what} tidak menampilkan data")

show("^Catatan 3$")
tap("^Pilih isi widget$") if len([n for n in nodes() if n[1] == "Pilih isi widget"]) == 1 else None
if not wait("^Pilih (catatan|kebiasaan|anggaran)$", 5):
    # Beberapa widget sehalaman: pakai ikon terdekat di atas judul catatannya.
    page = nodes()
    x, y = find("^Catatan 3$", page)[2]
    icon = min((n for n in page if n[1] == "Pilih isi widget"), key=lambda n: abs(n[2][1] - y) + abs(n[2][0] - x))
    adb("shell", "input", "tap", str(icon[2][0]), str(icon[2][1]))
wait("^Pilih catatan$") or fail("pemilih catatan tidak terbuka dari widget")
shot("pemilih")
tap("^Catatan 5$")
show("^Catatan 5$")
shot("catatan-diganti")

# Proses dimatikan seperti saat Android butuh memori: ketukan widget harus membangunkannya lagi.
adb("shell", "am", "kill", PKG)
show("^Centang Minum air")
tap("^Centang Minum air")
show("^Batalkan centang Minum air")
shot("kebiasaan-dicentang")
show("^Selesaikan ")
task = find("^Selesaikan ")[1]
tap("^" + re.escape(task) + "$")
wait("^Urungkan$") or fail("tidak ada Urungkan setelah mencentang")
shot("tugas-dicentang")
tap("^Urungkan$")
wait("^" + re.escape(task) + "$") or fail("tugas tidak kembali setelah diurungkan")
show("^Mulai fokus$")
tap("^Mulai fokus$")
show("^Jeda$")
shot("fokus-berjalan")

log = adb("logcat", "-d", check=False)
(OUT / "logcat.txt").write_text(log)
if re.search(r"FATAL EXCEPTION[\s\S]{0,300}Process: " + re.escape(PKG), log):
    fail("aplikasi crash")
if "Widget gagal memuat" in log:
    fail("ada widget yang gagal memuat data")
print("LULUS")
