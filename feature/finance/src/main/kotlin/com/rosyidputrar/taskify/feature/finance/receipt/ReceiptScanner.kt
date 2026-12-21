package com.rosyidputrar.taskify.feature.finance.receipt

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult

/**
 * Pembuka pemindai struk. Utamanya pemindai dokumen Google Play Services: UI kamera milik Google
 * (potong & luruskan otomatis, bisa juga ambil dari galeri) sehingga Taskify TIDAK butuh izin
 * kamera. Bila Play Services tidak ada/gagal (HP tanpa GMS, modul belum bisa diunduh), jatuh ke
 * pemilih foto sistem — tetap bisa memakai foto struk yang sudah ada.
 *
 * @param onImage URI gambar struk terpilih.
 * @param onCancel pengguna menutup pemindai/pemilih tanpa memilih apa pun.
 * @param onFallback dipanggil (dengan alasan) saat beralih ke pemilih foto.
 * @return fungsi untuk membuka pemindai.
 */
@Composable
fun rememberReceiptScanner(
    onImage: (String) -> Unit,
    onCancel: () -> Unit,
    onFallback: (String) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val image by rememberUpdatedState(onImage)
    val cancel by rememberUpdatedState(onCancel)
    val fallback by rememberUpdatedState(onFallback)

    // Dibuka → terkunci sampai hasil/batal kembali: ketukan ganda tidak membuka dua pemindai.
    val session = remember { ScannerSession() }
    DisposableEffect(Unit) {
        session.disposed = false
        onDispose { session.disposed = true }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        session.launching = false
        if (uri != null) image(uri.toString()) else cancel()
    }
    val scanner = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        session.launching = false
        val uri = if (result.resultCode == Activity.RESULT_OK) {
            GmsDocumentScanningResult.fromActivityResultIntent(result.data)?.pages?.firstOrNull()?.imageUri
        } else null
        if (uri != null) image(uri.toString()) else cancel()
    }
    return remember(context) {
        {
            if (!session.launching && !session.disposed) {
                session.launching = true
                // Launcher yang sudah dilepas (layar ditinggal/rotasi sebelum Task selesai) melempar
                // IllegalStateException — di listener Task itu crash, jadi selalu dibungkus.
                val pickPhoto = {
                    if (session.disposed) {
                        session.launching = false
                    } else {
                        runCatching { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                            .onFailure { session.launching = false }
                    }
                }
                val toGallery = {
                    if (!session.disposed) fallback("Pemindai Google tidak tersedia — pilih foto struk dari galeri")
                    pickPhoto()
                }
                val activity = context.findActivity()
                if (activity == null) {
                    pickPhoto()
                } else {
                    val options = GmsDocumentScannerOptions.Builder()
                        .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                        .setGalleryImportAllowed(true)
                        .setPageLimit(1)
                        .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
                        .build()
                    runCatching {
                        GmsDocumentScanning.getClient(options).getStartScanIntent(activity)
                            .addOnSuccessListener { sender ->
                                if (session.disposed) {
                                    session.launching = false
                                    return@addOnSuccessListener
                                }
                                runCatching { scanner.launch(IntentSenderRequest.Builder(sender).build()) }
                                    .onFailure { session.launching = false }
                            }
                            .addOnFailureListener { toGallery() }
                    }.onFailure { toGallery() }
                }
            }
        }
    }
}

/** Keadaan pemindai yang bertahan antar-rekomposisi (bukan state Compose: tidak memicu gambar ulang). */
private class ScannerSession {
    @Volatile var launching = false
    @Volatile var disposed = false
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
