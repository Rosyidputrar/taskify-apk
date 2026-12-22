package com.rosyidputrar.taskify.core.domain.sandi

/**
 * Upaya menulis isi teks biasa (isi/mood) ke catatan atau entri jurnal TERKUNCI lewat jalur biasa
 * (mis. Asisten AI, tangkap cepat). Ditolak di perangkat dengan pesan jelas — server juga akan
 * menolaknya (CHECK), tetapi diam-diam di antrean upload.
 */
class LockedContentException(message: String) : IllegalStateException(message)
