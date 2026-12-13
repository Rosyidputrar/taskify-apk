package com.rosyidputrar.taskify.feature.sandi

import androidx.core.content.FileProvider

/**
 * Provider terpisah dari `${applicationId}.files` (core/files): manifest merger membedakan
 * provider berdasarkan nama kelas, jadi dua FileProvider dengan authority berbeda butuh subclass
 * masing-masing. Dipakai hanya untuk foto QR sementara di cache.
 */
class SandiQrFileProvider : FileProvider()
