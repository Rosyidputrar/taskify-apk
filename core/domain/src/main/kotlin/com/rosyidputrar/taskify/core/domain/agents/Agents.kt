package com.rosyidputrar.taskify.core.domain.agents

import com.rosyidputrar.taskify.core.domain.time.Dates

/**
 * Agen AI yang tersambung lewat MCP. [scopes] dibiarkan berupa teks: izin baru dari server yang belum dikenal
 * versi aplikasi ini ikut terkirim lagi saat disimpan, bukan hilang diam-diam.
 */
data class Agent(
    val id: String,
    val name: String,
    /** 4 karakter terakhir token, untuk mengenali. */
    val hint: String,
    val scopes: Set<String>,
    /** null = tanpa batas waktu. */
    val expiresAt: String?,
    val lastUsedAt: String?,
    val lastClient: String?,
)

/** Satu perubahan yang dibuat agen. [title] null = itemnya sudah dihapus permanen. */
data class AgentCall(
    val id: String,
    val agentId: String,
    val agentName: String,
    val tool: String,
    val entityType: String?,
    val entityId: String?,
    val title: String?,
    val undone: Boolean,
    val canUndo: Boolean,
    val createdAt: String,
)

enum class AgentAccess(val label: String) { None("Mati"), Read("Baca"), Write("Baca & tulis") }

/** Bagian yang izinnya diatur terpisah; sama dengan SCOPE_AREAS di server. */
enum class AgentArea(val key: String, val label: String, val detail: String, val personal: Boolean = false, val canShare: Boolean = false) {
    Tasks("tasks", "Tugas", "Tugas, subtugas, dan nama daftar"),
    Notes("notes", "Catatan", "Catatan yang tidak dikunci"),
    Vault("vault", "Vault Kode", "Snippet, project, dan versi zip. Bukan konfigurasi"),
    Files("files", "Berkas", "Berkas sementara", canShare = true),
    Finance("finance", "Keuangan", "Dompet, transaksi, dan anggaran", personal = true),
    Journal("journal", "Jurnal", "Jurnal yang tidak dikunci, termasuk mood", personal = true),
    Habits("habits", "Kebiasaan", "Pencapaian dan menit pemakaian HP, tanpa isi jurnal atau transaksi", personal = true),
}

/** Paket siap pakai. Data pribadi sengaja tidak ada di paket mana pun: harus dinyalakan sendiri. */
enum class AgentPreset(val label: String, val detail: String, val scopes: Set<String>) {
    Daily("Asisten harian", "Baca dan tulis tugas serta catatan", AgentScopes.of(AgentAccess.Write, AgentArea.Tasks, AgentArea.Notes)),
    Coding(
        "Agen ngoding", "Asisten harian, ditambah Vault Kode dan Berkas",
        AgentScopes.of(AgentAccess.Write, AgentArea.Tasks, AgentArea.Notes, AgentArea.Vault, AgentArea.Files),
    ),
    ReadOnly(
        "Hanya baca", "Melihat tugas, catatan, Vault Kode, dan Berkas tanpa mengubah",
        AgentScopes.of(AgentAccess.Read, AgentArea.Tasks, AgentArea.Notes, AgentArea.Vault, AgentArea.Files),
    ),
}

/** Aturan izin: membagikan menyertakan menulis, menulis menyertakan membaca. */
object AgentScopes {
    fun of(access: AgentAccess, vararg areas: AgentArea): Set<String> = areas.fold(emptySet()) { s, a -> with(s, a, access) }

    fun access(scopes: Set<String>, area: AgentArea): AgentAccess = when {
        "${area.key}:write" in scopes -> AgentAccess.Write
        "${area.key}:read" in scopes -> AgentAccess.Read
        else -> AgentAccess.None
    }

    /** Menurunkan akses juga mencabut izin membagikan. */
    fun with(scopes: Set<String>, area: AgentArea, access: AgentAccess): Set<String> {
        val rest = scopes.filterNotTo(mutableSetOf()) { it.startsWith("${area.key}:") }
        return when (access) {
            AgentAccess.None -> rest
            AgentAccess.Read -> rest + "${area.key}:read"
            AgentAccess.Write -> rest + setOf("${area.key}:read", "${area.key}:write") + (if (canShare(scopes, area)) setOf("${area.key}:share") else emptySet())
        }
    }

    fun canShare(scopes: Set<String>, area: AgentArea) = "${area.key}:share" in scopes

    fun withShare(scopes: Set<String>, area: AgentArea, share: Boolean): Set<String> =
        if (share) with(scopes, area, AgentAccess.Write) + "${area.key}:share" else scopes - "${area.key}:share"
}

enum class AgentState { Active, Expiring, Expired }

/** Aplikasi agen dan cara menyambungkannya. */
enum class AgentClient(val label: String) { Claude("Claude"), ClaudeCode("Claude Code"), Cursor("Cursor"), Other("Lainnya") }

/** Satu nilai yang disalin sendiri-sendiri. [secret] = memuat token. */
data class SetupField(val label: String, val value: String, val secret: Boolean = false)
data class AgentSetup(val steps: List<String>, val fields: List<SetupField>)

object AgentText {
    const val MAX_NAME = 60
    private const val DAY_MS = 86_400_000L
    private const val EXPIRING_DAYS = 7
    /** Wilayah database: tanpa ini fungsi berjalan di dekat pemanggil dan setiap perintah sekitar 5x lebih lambat. */
    private const val DATABASE_REGION = "ap-northeast-2"

    /** Pilihan masa berlaku yang diterima server; null = tanpa batas. */
    val EXPIRY_DAYS: List<Int?> = listOf(7, 30, 90, 365, null)
    fun expiryLabel(days: Int?) = when (days) { null -> "Selalu"; 365 -> "1 tahun"; else -> "$days hari" }

    fun state(expiresAt: String?, now: Long): AgentState {
        val left = (expiresAt?.let(Dates::parseTimestampMillis) ?: return AgentState.Active) - now
        return if (left <= 0) AgentState.Expired else if (left < EXPIRING_DAYS * DAY_MS) AgentState.Expiring else AgentState.Active
    }

    fun expiry(expiresAt: String?, now: Long): String {
        val left = (expiresAt?.let(Dates::parseTimestampMillis) ?: return "Tanpa batas waktu") - now
        if (left <= 0) return "Sudah berakhir"
        val days = (left + DAY_MS - 1) / DAY_MS
        return if (days == 1L) "Berakhir hari ini atau besok" else "Berakhir $days hari lagi"
    }

    fun ago(at: String, now: Long): String {
        val minutes = (now - (Dates.parseTimestampMillis(at) ?: return "")) / 60_000
        return when {
            minutes < 1 -> "baru saja"
            minutes < 60 -> "$minutes menit lalu"
            minutes < 1440 -> "${minutes / 60} jam lalu"
            else -> "${minutes / 1440} hari lalu"
        }
    }

    fun usage(agent: Agent, now: Long): String =
        agent.lastUsedAt?.let { "Dipakai ${ago(it, now)}" + (agent.lastClient?.let { c -> " oleh $c" } ?: "") } ?: "Belum pernah dipakai"

    /** "Tugas, Catatan (baca saja)" · "Tugas, Catatan · baca saja" */
    fun scopes(scopes: Set<String>): String {
        val on = AgentArea.entries.map { it to AgentScopes.access(scopes, it) }.filter { it.second != AgentAccess.None }
        if (on.isEmpty()) return "Tanpa izin"
        val readOnly = on.all { it.second == AgentAccess.Read }
        return on.joinToString(", ") { (area, access) ->
            area.label + when {
                AgentScopes.canShare(scopes, area) -> " (bisa membagikan)"
                !readOnly && access == AgentAccess.Read -> " (baca saja)"
                else -> ""
            }
        } + if (readOnly) " · baca saja" else ""
    }

    private val VERBS = mapOf(
        "create_task" to "membuat tugas", "update_task" to "mengubah tugas", "complete_task" to "menyelesaikan tugas", "reopen_task" to "membuka kembali tugas",
        "create_note" to "membuat catatan", "append_note" to "menambah isi catatan", "update_note" to "mengubah catatan",
        "create_snippet" to "menyimpan snippet", "update_snippet" to "mengubah snippet", "create_project" to "membuat project",
        "start_version_upload" to "mulai mengunggah versi project", "finish_version_upload" to "menambah versi project",
        "start_file_upload" to "mulai mengunggah berkas", "finish_file_upload" to "mengunggah berkas", "update_file" to "mengubah berkas",
        "share_file" to "membagikan berkas ke publik",
        "add_transaction" to "mencatat transaksi", "update_transaction" to "mengubah transaksi",
        "create_journal_entry" to "menulis jurnal", "append_journal_entry" to "menambah isi jurnal", "tick_habit" to "mengisi kebiasaan",
    )
    /** Alat yang belum dikenal versi ini tetap punya kalimat. */
    fun action(tool: String) = VERBS[tool] ?: "menjalankan $tool"

    fun mcpUrl(supabaseUrl: String) = "${supabaseUrl.trimEnd('/')}/functions/v1/mcp?forceFunctionRegion=$DATABASE_REGION"

    fun setup(client: AgentClient, url: String, token: String): AgentSetup {
        val address = SetupField("Alamat", url)
        val headers = listOf(SetupField("Nama header", "Authorization"), SetupField("Nilai header", "Bearer $token", secret = true))
        return when (client) {
            AgentClient.Claude -> AgentSetup(
                listOf(
                    "Buka Claude, lalu Setelan › Konektor › Tambah konektor kustom.", "Tempel Alamat.",
                    "Buka bagian header permintaan, lalu tempel Nama header dan Nilai header.",
                ),
                listOf(address) + headers,
            )
            AgentClient.ClaudeCode -> AgentSetup(
                listOf("Jalankan perintah ini di terminal, lalu buka Claude Code."),
                listOf(SetupField("Perintah", "claude mcp add --transport http taskify \"$url\" --header \"Authorization: Bearer $token\"", secret = true)),
            )
            AgentClient.Cursor -> AgentSetup(
                listOf("Tambahkan ke berkas ~/.cursor/mcp.json di laptop, lalu mulai ulang Cursor."),
                listOf(
                    SetupField(
                        "Isi berkas",
                        "{\n  \"mcpServers\": {\n    \"taskify\": {\n      \"url\": \"$url\",\n      \"headers\": { \"Authorization\": \"Bearer $token\" }\n    }\n  }\n}",
                        secret = true,
                    ),
                ),
            )
            AgentClient.Other -> AgentSetup(listOf("Pakai jenis Streamable HTTP dengan alamat dan header ini."), listOf(address) + headers)
        }
    }
}
