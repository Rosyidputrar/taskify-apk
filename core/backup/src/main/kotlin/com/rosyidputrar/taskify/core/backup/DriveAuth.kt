package com.rosyidputrar.taskify.core.backup

import android.accounts.Account
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Hasil meminta akses Drive. */
sealed interface DriveAccess {
    data class Granted(val token: String) : DriveAccess
    /** Layar izin Google harus ditampilkan dulu. */
    class NeedsConsent(val intent: PendingIntent) : DriveAccess
}

/** Token akses Google Drive. Token tidak disimpan aplikasi; Play Services yang mengelolanya. */
interface DriveAuth {
    /** [account] null = pengguna memilih akun. */
    suspend fun request(account: String?): DriveAccess
    /** Token dari layar izin. */
    fun fromConsent(data: Intent?): String
    /** Buang token yang ditolak server supaya permintaan berikutnya mendapat yang baru. */
    suspend fun invalidate(token: String)
    suspend fun revoke(account: String)
}

/**
 * `drive.file`: aplikasi hanya bisa melihat berkas yang dibuatnya sendiri, bukan isi Drive lainnya.
 * OAuth client tipe Android dikenali Google dari nama paket + SHA-1 kunci APK, jadi tidak ada client
 * id maupun rahasia di aplikasi.
 */
class GoogleDriveAuth(private val context: Context) : DriveAuth {
    private val client by lazy { Identity.getAuthorizationClient(context) }

    override suspend fun request(account: String?): DriveAccess {
        if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) != ConnectionResult.SUCCESS) {
            throw BackupException(BackupProblem.NoPlayServices)
        }
        val request = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(SCOPE)))
        if (account != null) request.setAccount(Account(account, GOOGLE))
        val result = try {
            client.authorize(request.build()).await()
        } catch (e: ApiException) {
            throw e.toBackup()
        }
        result.pendingIntent?.takeIf { result.hasResolution() }?.let { return DriveAccess.NeedsConsent(it) }
        return DriveAccess.Granted(result.token())
    }

    override fun fromConsent(data: Intent?): String = try {
        client.getAuthorizationResultFromIntent(data ?: throw BackupException(BackupProblem.Cancelled)).token()
    } catch (e: ApiException) {
        throw e.toBackup()
    }

    override suspend fun invalidate(token: String) {
        runCatching { client.clearToken(ClearTokenRequest.builder().setToken(token).build()).await() }.rethrowCancellation()
    }

    override suspend fun revoke(account: String) {
        runCatching {
            client.revokeAccess(RevokeAccessRequest.builder().setAccount(Account(account, GOOGLE)).setScopes(listOf(Scope(SCOPE))).build()).await()
        }.rethrowCancellation()
    }

    /** Izin per scope bisa tidak dicentang pengguna walau layarnya disetujui. */
    private fun AuthorizationResult.token(): String {
        if (SCOPE !in grantedScopes) throw BackupException(BackupProblem.ScopeDenied)
        return accessToken ?: throw BackupException(BackupProblem.Permission)
    }

    private fun ApiException.toBackup(): BackupException = BackupException(
        when {
            // Play Services memakai kode umum dengan "[28444] Developer console is not set up correctly".
            statusCode == CommonStatusCodes.DEVELOPER_ERROR || message.orEmpty().contains("28444") -> BackupProblem.NotConfigured
            statusCode == CommonStatusCodes.CANCELED -> BackupProblem.Cancelled
            statusCode == CommonStatusCodes.NETWORK_ERROR || statusCode == CommonStatusCodes.TIMEOUT -> BackupProblem.Network
            statusCode == CommonStatusCodes.SIGN_IN_REQUIRED || statusCode == CommonStatusCodes.INVALID_ACCOUNT -> BackupProblem.Permission
            else -> BackupProblem.Unknown
        },
        cause = this,
    )

    companion object {
        const val SCOPE = "https://www.googleapis.com/auth/drive.file"
        private const val GOOGLE = "com.google"
    }
}

private fun <T> Result<T>.rethrowCancellation() {
    exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) throw it }
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { if (cont.isActive) cont.resume(it) }
    addOnFailureListener { if (cont.isActive) cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}
