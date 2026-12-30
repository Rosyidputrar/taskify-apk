package com.rosyidputrar.taskify.core.backup

/** Galat backup dengan pesan siap tampil. */
class BackupException(val problem: BackupProblem, message: String = problem.message, cause: Throwable? = null) : Exception(message, cause)

/**
 * @param retry gangguan sementara: dicoba lagi otomatis.
 * @param needsUser backup otomatis macet sampai pengguna bertindak → diberitahukan.
 */
enum class BackupProblem(val message: String, val retry: Boolean = false, val needsUser: Boolean = false) {
    Network("Tidak bisa terhubung ke Google Drive. Periksa internet.", retry = true),
    Server("Google Drive sedang sibuk. Dicoba lagi nanti.", retry = true),
    NotSynced("Data belum selesai disinkronkan ke HP ini. Backup menunggu supaya isinya lengkap.", retry = true),
    Permission("Izin Google Drive tidak berlaku lagi. Hubungkan ulang di Pengaturan.", needsUser = true),
    DriveFull("Penyimpanan Google Drive penuh. Kosongkan sedikit ruang lalu coba lagi.", needsUser = true),
    PasswordLost("Sandi backup di HP ini tidak bisa dibuka lagi. Atur ulang di Pengaturan.", needsUser = true),
    NotConfigured("Google Drive belum disiapkan untuk aplikasi ini (OAuth client atau Drive API di Google Cloud). Lihat README bagian Backup.", needsUser = true),
    NoPlayServices("Layanan Google Play tidak tersedia di HP ini."),
    FileMissing("Berkas backup itu sudah tidak ada di Google Drive."),
    TooLarge("Berkas backup itu terlalu besar untuk dibuka di HP ini."),
    Cancelled("Menghubungkan Google Drive dibatalkan."),
    ScopeDenied("Izin menyimpan ke Google Drive tidak dicentang. Hubungkan lagi lalu izinkan aksesnya."),
    Damaged("Berkas yang terunggah tidak utuh. Dicoba lagi nanti.", retry = true),
    Unknown("Backup gagal. Coba lagi.", retry = true),
}
