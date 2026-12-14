package com.rosyidputrar.taskify.core.data

import android.content.Context
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.functions.Functions
import io.github.jan.supabase.postgrest.Postgrest

/** Konfigurasi server dari BuildConfig aplikasi. */
data class ServerConfig(
    val supabaseUrl: String,
    val supabaseKey: String,
    val powerSyncUrl: String,
) {
    val isComplete: Boolean get() = supabaseUrl.isNotBlank() && supabaseKey.isNotBlank() && powerSyncUrl.isNotBlank()
}

/**
 * Satu-satunya Supabase client: auth, unggah antrean PowerSync, dan Edge Functions.
 * Membaca data TIDAK lewat sini — semua baca dari SQLite lokal.
 * D-05: sesi disimpan lewat [createEncryptedSessionManager] (AES-256-GCM + Keystore),
 * bukan SessionManager bawaan supabase-kt yang plaintext di SharedPreferences.
 */
fun createTaskifySupabase(config: ServerConfig, context: Context): SupabaseClient =
    createSupabaseClient(supabaseUrl = config.supabaseUrl, supabaseKey = config.supabaseKey) {
        install(Auth) {
            // Sesi disimpan di perangkat & di-refresh otomatis: aplikasi tetap terbuka saat offline.
            alwaysAutoRefresh = true
            autoLoadFromStorage = true
            // Keystore rusak/tidak tersedia: FAIL-CLOSED. Jangan pakai penyimpanan bawaan
            // supabase-kt yang menulis token plaintext; pakai sesi di memori saja (pengguna perlu
            // masuk ulang setelah aplikasi ditutup, tetapi token tidak pernah bocor plaintext).
            sessionManager = runCatching { createEncryptedSessionManager(context, config.supabaseUrl) }
                .onFailure { android.util.Log.w("Taskify", "Sesi terenkripsi tidak tersedia; sesi disimpan di memori saja", it) }
                .getOrNull() ?: io.github.jan.supabase.auth.MemorySessionManager()
        }
        install(Postgrest)
        install(Functions)
    }
