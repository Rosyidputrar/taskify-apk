package com.rosyidputrar.taskify.core.domain.sandi

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Samarkan nilai konfigurasi untuk pratinjau mentah; kunci & komentar tetap terlihat. */
object ConfigMasker {
    const val MASK = "••••••"

    private val ENV_LINE = Regex("^(\\s*(?:export\\s+)?[A-Za-z_][A-Za-z0-9_.-]*\\s*=)(.*)$")

    fun mask(text: String, format: ConfigFormat): String =
        if (format == ConfigFormat.Json) {
            val element = runCatching { Json.parseToJsonElement(text) }.getOrNull()
            // JSON tidak valid: jangan tampilkan raw yang mungkin memuat rahasia.
            element?.let { Json.encodeToString(maskJson(it)) } ?: "[konfigurasi JSON tidak valid]"
        } else {
            maskEnv(text)
        }

    private fun maskJson(element: JsonElement): JsonElement = when (element) {
        is JsonObject -> JsonObject(element.mapValues { (_, v) -> maskJson(v) })
        is JsonArray -> JsonArray(element.map { maskJson(it) })
        is JsonPrimitive -> JsonPrimitive(MASK)
    }

    /**
     * .env mendukung nilai berkuotasi multiline; masker per baris biasa akan membocorkan baris
     * lanjutan. Telusuri state kutipan seperti parser.
     */
    private fun maskEnv(text: String): String {
        val lines = text.lines()
        val out = ArrayList<String>(lines.size)
        var openQuote: Char? = null
        lines.forEach { line ->
            if (openQuote != null) {
                out += MASK
                if (line.contains(openQuote!!)) openQuote = null
                return@forEach
            }
            val trimmed = line.trimStart()
            if (trimmed.startsWith("#")) {
                out += line
                return@forEach
            }
            val m = ENV_LINE.find(line)
            if (m == null) {
                out += line
                return@forEach
            }
            val value = m.groupValues[2].trim()
            val quote = value.firstOrNull()?.takeIf { it == '"' || it == '\'' }
            if (quote != null && value.indexOf(quote, 1) < 0) {
                out += m.groupValues[1] + MASK
                openQuote = quote
            } else {
                out += m.groupValues[1] + if (value.isBlank()) "" else MASK
            }
        }
        return out.joinToString("\n")
    }
}
