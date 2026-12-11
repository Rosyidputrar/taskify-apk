# JSch memuat hampir semua algoritmenya lewat refleksi, dengan nama kelas disusun sebagai string:
#   com.jcraft.jsch.DHEC256, DHEC384, ECDH, Curve25519   → key exchange
#   com.jcraft.jsch.KeyPairGenECDSA                      → pembuatan kunci
#   com.jcraft.jsch.jce.AES256CTR, HMACSHA2, SignatureECDSA → cipher/MAC/tanda tangan
# R8 tidak melihat pemakaian itu, jadi kelasnya dibuang di build rilis dan SSH gagal saat
# dijalankan (bukan saat compile):
#   ClassNotFoundException: com.jcraft.jsch.jce.KeyPairGenECDSA
#   ClassNotFoundException: com.jcraft.jsch.DHEC256
# Build debug tidak minify, jadi gejala ini tidak pernah muncul saat pengujian debug.
#
# Karena mekanismenya "panggil berdasarkan nama", seluruh pustaka harus dipertahankan — aturan
# yang hanya menutup sebagian paket akan lolos untuk satu algoritma lalu gagal di algoritma lain.
-keep class com.jcraft.jsch.** { *; }

# Algoritma opsional yang memang tidak dipakai boleh absen tanpa menggagalkan build.
-dontwarn com.jcraft.jsch.**
-dontwarn org.bouncycastle.**
