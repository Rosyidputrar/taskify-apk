package com.rosyidputrar.taskify.core.auth

import com.rosyidputrar.taskify.core.domain.auth.AuthFailure
import com.rosyidputrar.taskify.core.domain.auth.GateStatus
import com.rosyidputrar.taskify.core.domain.auth.OFFLINE_GRACE_MILLIS
import com.rosyidputrar.taskify.core.domain.auth.decodeJwtPayload
import com.rosyidputrar.taskify.core.domain.auth.gateStatus
import com.rosyidputrar.taskify.core.domain.auth.mfaStatus
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.SignOutScope
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.exception.AuthRestException
import io.github.jan.supabase.auth.mfa.FactorType
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.auth.user.UserSession
import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.exceptions.RestException
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

sealed interface AuthState {
    data object Loading : AuthState
    data object SignedOut : AuthState
    data class SignedIn(val userId: String, val email: String?, val gate: GateStatus) : AuthState
}

data class TotpFactor(val id: String, val name: String)

data class TotpEnrollment(val factorId: String, val secret: String, val uri: String)

/** Tantangan WebAuthn dari server: [optionsJson] diteruskan apa adanya ke Credential Manager. */
data class PasskeyChallenge(val challengeId: String, val optionsJson: String)

/** Passkey terdaftar di akun. Waktu dalam epoch ms (null = belum pernah dipakai). */
data class Passkey(val id: String, val name: String, val createdAtMs: Long?, val lastUsedAtMs: Long?)

/**
 * Operasi passkey akun (Supabase Auth `/passkeys/…`). Antarmuka supaya ViewModel bisa dites
 * tanpa server; implementasinya [AuthRepository].
 */
/** Masuk dengan email & password (antarmuka supaya layar masuk bisa dites tanpa server). */
interface PasswordAuth {
    suspend fun signIn(email: String, password: String)
}

interface PasskeyAuth {
    /** Tantangan masuk tanpa email (discoverable credential). */
    suspend fun passkeySignInChallenge(): PasskeyChallenge

    /** Kirim jawaban Credential Manager; sukses → sesi tersimpan & status jadi masuk. */
    suspend fun passkeySignIn(challengeId: String, credentialJson: String)

    suspend fun passkeyRegistrationChallenge(): PasskeyChallenge
    suspend fun passkeyRegister(challengeId: String, credentialJson: String): Passkey
    suspend fun passkeys(): List<Passkey>
    suspend fun renamePasskey(id: String, name: String): Passkey
    suspend fun deletePasskey(id: String)
}

/** Error auth yang sudah diklasifikasi untuk diterjemahkan ke pesan (lihat AuthMessages). */
class AuthError(val failure: AuthFailure) : Exception(failure.message)

/**
 * Sumber kebenaran status login + gerbang MFA. Sesi Supabase disimpan di perangkat dan
 * di-refresh otomatis, jadi saat offline aplikasi tetap terbuka dengan sesi terakhir.
 */
// Passkey supabase-kt 3.9.0 masih @SupabaseExperimental (API server sudah stabil di Supabase Auth).
@OptIn(io.github.jan.supabase.annotations.SupabaseExperimental::class)
class AuthRepository(
    private val supabase: SupabaseClient,
    private val trustStore: MfaTrustStore,
    private val network: NetworkMonitor,
    scope: CoroutineScope,
) : PasswordAuth, PasskeyAuth {
    private val auth get() = supabase.auth

    /** User yang sudah lolos gerbang sejak aplikasi dibuka (proses ini hidup). */
    @Volatile private var launchUser: String? = null

    /** Faktor terverifikasi terakhir yang diketahui per user (sesi hasil refresh bisa tanpa user). */
    private val knownVerified = mutableMapOf<String, Boolean>()

    private val gateTick = MutableStateFlow(0)

    val state: StateFlow<AuthState> = combine(auth.sessionStatus, gateTick, network.online) { status, _, online ->
        when (status) {
            SessionStatus.Initializing -> AuthState.Loading
            is SessionStatus.NotAuthenticated -> AuthState.SignedOut
            // Refresh gagal (mis. offline): sesi tersimpan tetap dipakai — sama dengan webapp.
            is SessionStatus.RefreshFailure -> auth.currentSessionOrNull()?.let { signedIn(it, online) } ?: AuthState.SignedOut
            is SessionStatus.Authenticated -> signedIn(status.session, online)
        }
    }.stateIn(scope, SharingStarted.Eagerly, AuthState.Loading)

    private fun signedIn(session: UserSession, online: Boolean): AuthState {
        val user = session.user
        val userId = user?.id ?: subjectOf(session.accessToken) ?: return AuthState.SignedOut
        val factorStates = user?.factors?.map { it.isVerified }
        val verified = hasVerifiedFactor(factorStates, knownVerified[userId])
        if (!factorStates.isNullOrEmpty()) knownVerified[userId] = verified
        val mfa = mfaStatus(session.accessToken, verified)
        val gate = gateStatus(mfa, userId, System.currentTimeMillis(), online, trustStore.read(), launchUser, trustStore.lastVerifiedAt())
        if (gate == GateStatus.Ok) launchUser = userId
        return AuthState.SignedIn(userId, user?.email, gate)
    }

    private fun refreshGate() { gateTick.value++ }

    /**
     * Masuk dengan batas waktu: tanpa ini, permintaan yang menggantung (jaringan setengah putus,
     * server tidak menjawab) membuat tombol "Masuk" berputar tanpa akhir.
     */
    override suspend fun signIn(email: String, password: String): Unit = guard {
        try {
            withTimeout(SIGN_IN_TIMEOUT_MS) {
                auth.signInWith(Email) {
                    this.email = email.trim()
                    this.password = password
                }
            }
        } catch (e: TimeoutCancellationException) {
            throw AuthError(AuthFailure(network = true, status = null, code = "timeout", message = "Server tidak menjawab dalam ${SIGN_IN_TIMEOUT_MS / 1000} detik."))
        }
    }

    // ================================================================== passkey

    override suspend fun passkeySignInChallenge(): PasskeyChallenge = guard {
        auth.passkeys.startAuthentication().let { PasskeyChallenge(it.challengeId, it.options.toString()) }
    }

    override suspend fun passkeySignIn(challengeId: String, credentialJson: String) {
        guard { auth.passkeys.verifyAuthentication(challengeId, credentialJson) }
    }

    /**
     * Workaround bug `supabase-kt` 3.9.0: `PasskeyRegistrationResponse` memakai `InstantSerializer`
     * (string ISO-8601) untuk `expires_at`, padahal Supabase Auth mengembalikan Unix timestamp
     * integer (seperti `PasskeyAuthenticationOptionsResponse` yang memakai `UnixTimestampSerializer`).
     * Panggil endpoint `/auth/v1/passkeys/registration/options` langsung lalu parse `challenge_id`
     * dan `options` tanpa bergantung pada tipe `expires_at`.
     */
    override suspend fun passkeyRegistrationChallenge(): PasskeyChallenge = guard {
        val token = freshAccessToken()
            ?: throw AuthError(AuthFailure(network = false, status = 401, code = "no_session", message = "Sesi masuk tidak ditemukan."))
        val response = supabase.httpClient.post(auth.resolveUrl("passkeys/registration/options")) {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        if (!response.status.isSuccess()) throw auth.parseErrorResponse(response)
        parsePasskeyChallengeResponse(response.bodyAsText())
    }

    private suspend fun freshAccessToken(): String? {
        val session = auth.currentSessionOrNull() ?: return auth.currentAccessTokenOrNull()
        if (session.expiresAt <= Clock.System.now() + 30.seconds) {
            runCatching { auth.refreshCurrentSession() }
                .onFailure { if (it is CancellationException) throw it }
        }
        return auth.currentAccessTokenOrNull()
    }

    override suspend fun passkeyRegister(challengeId: String, credentialJson: String): Passkey = guard {
        auth.passkeys.verifyRegistration(challengeId, credentialJson).let {
            Passkey(it.id, it.friendlyName.orEmpty(), it.createdAt.toEpochMilliseconds(), null)
        }
    }

    override suspend fun passkeys(): List<Passkey> = guard {
        auth.passkeys.list().map { Passkey(it.id, it.friendlyName.orEmpty(), it.createdAt?.toEpochMilliseconds(), it.lastUsedAt?.toEpochMilliseconds()) }
    }

    override suspend fun renamePasskey(id: String, name: String): Passkey = guard {
        auth.passkeys.update(id, name.trim()).let { Passkey(it.id, it.friendlyName.orEmpty(), it.createdAt?.toEpochMilliseconds(), it.lastUsedAt?.toEpochMilliseconds()) }
    }

    override suspend fun deletePasskey(id: String) {
        guard { auth.passkeys.delete(id) }
    }

    /**
     * Keluar global (mencabut refresh token) butuh internet; bila gagal tetap keluarkan sesi di
     * perangkat ini supaya pengguna tidak "tertahan" login padahal datanya sudah dikosongkan.
     */
    suspend fun signOut() {
        launchUser = null
        try {
            auth.signOut(SignOutScope.GLOBAL)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            auth.signOut(SignOutScope.LOCAL)
        }
    }

    suspend fun verifiedTotpFactors(): List<TotpFactor> = guard {
        auth.mfa.retrieveFactorsForCurrentUser()
            .filter { it.isVerified && it.factorType == "totp" }
            .map { TotpFactor(it.id, it.friendlyName?.takeIf(String::isNotBlank) ?: "Authenticator") }
    }

    /**
     * Verifikasi kode. [remember]: true = percayai perangkat 30 hari, false = lupakan, null = jangan
     * ubah (mis. verifikasi authenticator cadangan dari Pengaturan).
     */
    suspend fun verify(factorId: String, code: String, remember: Boolean?) {
        val session = guard { auth.mfa.createChallengeAndVerify(factorId, code) }
        val userId = session.user?.id ?: auth.currentUserOrNull()?.id ?: subjectOf(session.accessToken)
        if (userId != null) {
            launchUser = userId
            knownVerified[userId] = true
            when (remember) {
                true -> trustStore.trust(userId)
                false -> trustStore.clear()
                null -> Unit
            }
            // Jejak lolos untuk masa tenggang offline — tapi BUKAN bila pengguna memilih untuk
            // tidak mengingat perangkat ini (remember == false): pilihannya dihormati.
            if (remember != false) trustStore.recordVerified()
        }
        refreshGate()
    }

    /** Mulai mendaftarkan authenticator baru (faktor lama yang belum terverifikasi dibersihkan). */
    suspend fun startEnrollment(friendlyName: String): TotpEnrollment = guard {
        val existing = auth.mfa.retrieveFactorsForCurrentUser()
        existing.filter { !it.isVerified }.forEach { auth.mfa.unenroll(it.id) }
        val name = friendlyName.trim().ifEmpty { "Taskify Android" }
        val unique = if (existing.any { it.isVerified && it.friendlyName == name }) "$name (${existing.size + 1})" else name
        val factor = auth.mfa.enroll(FactorType.TOTP, friendlyName = unique)
        TotpEnrollment(factor.id, factor.data.secret, factor.data.uri)
    }

    /** Hapus authenticator (butuh sesi aal2). Pemanggil wajib mencegah menghapus yang terakhir (MFA wajib). */
    suspend fun unenroll(factorId: String) = guard { auth.mfa.unenroll(factorId) }

    /**
     * Konfirmasi ulang offline HANYA bila perangkat pernah lolos verifikasi dalam masa tenggang
     * (24 jam). Tanpa jejak lolos sama sekali — atau sudah lewat tenggang — tombol lewati tidak
     * boleh ada gunanya: gerbang tetap Reverify sampai online (D-02).
     */
    fun canSkipReverifyOffline(): Boolean {
        val last = trustStore.lastVerifiedAt() ?: return false
        val now = System.currentTimeMillis()
        return last <= now && now - last < OFFLINE_GRACE_MILLIS
    }

    /** Lewati reverify untuk pembukaan ini — diam bila [canSkipReverifyOffline] false. */
    fun skipReverifyOffline() {
        if (!canSkipReverifyOffline()) return
        val userId = auth.currentUserOrNull()?.id ?: auth.currentSessionOrNull()?.let { subjectOf(it.accessToken) } ?: return
        launchUser = userId
        refreshGate()
    }

    /** "Lupakan perangkat ini": pembukaan berikutnya meminta kode lagi. */
    fun forgetDevice() {
        trustStore.clear()
    }

    fun currentUserId(): String? = (state.value as? AuthState.SignedIn)?.userId

    fun currentEmail(): String? = (state.value as? AuthState.SignedIn)?.email ?: auth.currentUserOrNull()?.email

    private fun subjectOf(token: String): String? =
        (decodeJwtPayload(token)?.get("sub") as? JsonPrimitive)?.content

    private suspend fun <T> guard(block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: AuthRestException) {
        throw AuthError(AuthFailure(network = false, status = e.statusCode, code = e.errorCode?.value ?: e.error, message = e.errorDescription))
    } catch (e: RestException) {
        throw AuthError(AuthFailure(network = false, status = e.statusCode, code = e.error, message = e.description ?: e.message))
    } catch (e: HttpRequestException) {
        throw AuthError(AuthFailure(network = true, status = null, code = null, message = e.message))
    } catch (e: IOException) {
        throw AuthError(AuthFailure(network = true, status = null, code = null, message = e.message))
    } catch (e: AuthError) {
        throw e
    } catch (e: Exception) {
        // Error di luar HTTP (Keystore, serialisasi sesi, R8, …): tetap jadi AuthError supaya
        // layar menampilkan pesan dan berhenti memuat — dulu lolos dan tombol berputar selamanya.
        throw AuthError(AuthFailure(network = false, status = null, code = e::class.java.simpleName, message = e.message ?: e::class.java.name))
    }

    companion object {
        const val SIGN_IN_TIMEOUT_MS = 30_000L
    }
}

/**
 * Status faktor terverifikasi dari data sesi tersimpan. `null`/daftar kosong berarti sesi hasil
 * refresh tidak membawa `factors` — status TIDAK DIKETAHUI, jadi pakai ingatan perangkat bila ada.
 * Bila sama sekali tidak ada ingatan, anggap punya faktor (Challenge) supaya pengguna tidak
 * diminta "Enroll" padahal authenticator-nya sudah terdaftar di server.
 */
internal fun hasVerifiedFactor(factorStates: List<Boolean>?, remembered: Boolean?): Boolean =
    when {
        // Sesi tanpa `user` (hasil refresh): status tidak diketahui → konservatif pakai ingatan.
        factorStates == null -> remembered ?: true
        // Daftar KOSONG = akun tidak punya faktor (UserInfo.factors non-null di supabase-kt),
        // jadi tawarkan Enroll. Dulu diperlakukan "tidak diketahui" → akun baru terjebak di
        // layar Verifikasi tanpa faktor yang bisa dipilih.
        factorStates.isEmpty() -> remembered ?: false
        else -> factorStates.any { it }
    }

/**
 * Parse respons JSON dari `/auth/v1/passkeys/registration/options` (dan endpoint challenge serupa)
 * tanpa bergantung pada format `expires_at` (Unix timestamp angka maupun string ISO-8601).
 */
internal fun parsePasskeyChallengeResponse(rawJson: String): PasskeyChallenge {
    val root = Json.parseToJsonElement(rawJson) as? JsonObject
        ?: throw IllegalStateException("Respons tantangan passkey bukan objek JSON.")
    val challengeId = (root["challenge_id"] as? JsonPrimitive)
        ?.takeIf { it.isString }
        ?.content
        ?.takeIf { it.isNotBlank() }
        ?: throw IllegalStateException("Respons tantangan passkey tidak memiliki challenge_id.")
    val options = root["options"] as? JsonObject
        ?: throw IllegalStateException("Respons tantangan passkey tidak memiliki options.")
    return PasskeyChallenge(challengeId, options.toString())
}
