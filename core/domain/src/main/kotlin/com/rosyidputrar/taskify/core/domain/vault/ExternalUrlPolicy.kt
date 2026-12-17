package com.rosyidputrar.taskify.core.domain.vault

import java.net.URI

/**
 * URL dari data sinkron tidak boleh langsung diteruskan ke `LocalUriHandler`: skema seperti
 * `intent:`, `file:`, `content:`, atau `javascript:` dapat membuka permukaan lain.
 * Hanya http/https dengan host yang boleh dibuka sebagai tautan eksternal.
 */
object ExternalUrlPolicy {
    fun openableOrNull(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (uri.host.isNullOrBlank()) return null
        return text
    }
}
