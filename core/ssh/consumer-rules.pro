# JSch memuat implementasi JCE-nya lewat refleksi: nama kelas disusun sebagai string
# ("com.jcraft.jsch.jce.KeyPairGenECDSA", "…AES256CTR", "…HMACSHA2", dst). R8 tidak melihat
# itu sebagai pemakaian, jadi kelasnya dibuang di build rilis dan SSH gagal saat dijalankan:
#   ClassNotFoundException: com.jcraft.jsch.jce.KeyPairGenECDSA
# Gejalanya hanya muncul di APK rilis (debug tidak minify), dan baru ketahuan ketika kunci
# SSH dibuat — bukan saat compile.
-keep class com.jcraft.jsch.jce.** { *; }
-keep class com.jcraft.jsch.jbcrypt.** { *; }
-keep class com.jcraft.jsch.jcraft.** { *; }

# Algoritma opsional yang memang tidak dipakai (EdDSA/BC) boleh absen tanpa menggagalkan build.
-dontwarn com.jcraft.jsch.**
-dontwarn org.bouncycastle.**
