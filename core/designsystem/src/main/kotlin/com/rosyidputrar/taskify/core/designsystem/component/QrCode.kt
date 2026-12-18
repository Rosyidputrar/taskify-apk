package com.rosyidputrar.taskify.core.designsystem.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * Kode QR digambar langsung dari teks (`otpauth://…`) — tidak bergantung pada gambar SVG dari
 * server. Selalu hitam di atas putih supaya terbaca kamera di tema gelap sekalipun.
 */
@Composable
fun QrCode(content: String, modifier: Modifier = Modifier, size: Dp = 200.dp, description: String = "Kode QR untuk aplikasi authenticator") {
    // Konten terlalu panjang / QR writer menolak: tampilkan pesan, jangan lempar exception ke UI.
    val matrix = remember(content) {
        runCatching {
            QRCodeWriter().encode(
                content,
                BarcodeFormat.QR_CODE,
                0,
                0,
                mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 2),
            )
        }.getOrNull()
    }
    if (matrix == null) {
        Box(
            modifier.size(size).semantics { contentDescription = "Kode QR gagal dibuat: isi terlalu panjang" },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "Kode QR gagal dibuat — isi terlalu panjang.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        return
    }
    Canvas(modifier.size(size).semantics { contentDescription = description }) {
        drawRect(Color.White)
        val cell = this.size.width / matrix.width
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                if (matrix.get(x, y)) {
                    drawRect(Color.Black, topLeft = Offset(x * cell, y * cell), size = Size(cell + 0.5f, cell + 0.5f))
                }
            }
        }
    }
}
