# Rute navigasi type-safe memakai kotlinx.serialization; aturan serializer dibawa library-nya.
# Tambahkan aturan khusus modul di sini bila R8 menghapus kelas yang dipakai lewat refleksi.

# Widget: Glance membuat ActionCallback lewat nama kelas (refleksi).
-keep class * implements androidx.glance.appwidget.action.ActionCallback { <init>(); }

# WorkManager (Room 2.6) membuat WorkDatabase_Impl lewat refleksi (Class.getDeclaredConstructor()).
# Aturan bawaan Room hanya "-keep class * extends RoomDatabase" — di R8 full mode (bawaan AGP 9)
# constructor-nya tetap dibuang → crash saat startup (NoSuchMethodException WorkDatabase_Impl.<init>).
-keep class * extends androidx.room.RoomDatabase { <init>(); }

# Asisten AI: markdown-renderer-m3 (com.mikepenz) + highlights (dev.snipme) dipanggil langsung
# (Compose/Kotlin biasa), bukan lewat nama kelas. Kedua AAR/JAR tidak membawa consumer rule dan
# tidak berisi `Class.forName`/`getDeclaredConstructor`/`ServiceLoader`, jadi keep `**` sebelumnya
# hanya menahan obfuscation + resource shrinking tanpa melindungi apa pun. Kelas model
# `@Serializable` dilindungi rule kotlinx-serialization; serializer-nya dirujuk statis.
# Gerbang `tools/verify-release-dex.py` di CI memeriksa kelas refleksi yang benar-benar dipakai
# (Glance ActionCallback, Room WorkDatabase_Impl, QuickJS, Koin, markdown/highlights) supaya
# regresi "kelas hilang" ketahuan tanpa keep selebar paket.
