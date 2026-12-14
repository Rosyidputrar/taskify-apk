package com.rosyidputrar.taskify.ui.gate

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rosyidputrar.taskify.core.auth.AuthRepository
import com.rosyidputrar.taskify.core.auth.AuthState
import com.rosyidputrar.taskify.core.auth.LockManager
import com.rosyidputrar.taskify.core.domain.auth.GateStatus
import com.rosyidputrar.taskify.session.SessionCoordinator
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Layar mana yang tampil: urutan gerbang sama dengan webapp (auth → MFA → database → PIN). */
sealed interface GateUi {
    data object Loading : GateUi

    /** Loading terlalu lama: splash dilepas dan pengguna diberi jalan keluar, bukan layar beku. */
    data object LoadingStalled : GateUi

    data object ConfigMissing : GateUi

    data object SignedOut : GateUi

    /** Logout berjalan: shell sudah dilepas, pembersihan data lokal sedang berlangsung. */
    data object SigningOut : GateUi

    data class Mfa(
        val status: GateStatus,
    ) : GateUi

    data object Preparing : GateUi

    data object Locked : GateUi

    data class Open(
        val displayName: String?,
    ) : GateUi
}

class GateViewModel(
    auth: AuthRepository?,
    coordinator: SessionCoordinator?,
    lock: LockManager,
) : ViewModel() {
    /** Loading yang melewati [STALL_MS] dianggap macet: tampilkan jalan keluar, bukan splash abadi. */
    private val stalled = MutableStateFlow(false)
    private var stallJob: Job? = null

    init {
        if (auth != null && coordinator != null) armStall()
    }

    private fun armStall() {
        stallJob?.cancel()
        stalled.value = false
        stallJob =
            viewModelScope.launch {
                delay(STALL_MS)
                stalled.value = true
            }
    }

    /** "Coba lagi" dari layar macet: beri sesi satu jendela waktu baru sebelum menyerah lagi. */
    fun retry() = armStall()

    val ui: StateFlow<GateUi> =
        if (auth == null || coordinator == null) {
            MutableStateFlow(GateUi.ConfigMissing)
        } else {
            combine(
                auth.state,
                combine(coordinator.readyUser, coordinator.signingOut) { ready, signing -> ready to signing },
                lock.state,
                coordinator.displayName,
                stalled,
            ) { authState, session, lockState, name, isStalled ->
                val (readyUser, signingOut) = session
                gateUiFor(authState, readyUser, lockState.locked, name, isStalled, signingOut)
            }.stateIn(viewModelScope, SharingStarted.Eagerly, GateUi.Loading)
        }

    companion object {
        const val STALL_MS = 8_000L
    }
}

/**
 * Pemetaan status gerbang (murni, agar bisa diuji tanpa repository): logout yang sedang
 * berjalan selalu menang supaya pengguna melihat progres pembersihan, bukan layar Masuk lebih
 * dulu. [readyUser] milik akun yang database-nya siap; [locked] dari kunci PIN perangkat.
 */
internal fun gateUiFor(
    authState: AuthState,
    readyUser: String?,
    locked: Boolean,
    displayName: String?,
    stalled: Boolean,
    signingOut: Boolean,
): GateUi =
    when {
        signingOut -> GateUi.SigningOut
        authState is AuthState.Loading -> if (stalled) GateUi.LoadingStalled else GateUi.Loading
        authState is AuthState.SignedOut -> GateUi.SignedOut
        authState is AuthState.SignedIn ->
            when {
                authState.gate != GateStatus.Ok -> GateUi.Mfa(authState.gate)
                readyUser != authState.userId -> GateUi.Preparing
                locked -> GateUi.Locked
                else -> GateUi.Open(displayName)
            }
        else -> GateUi.Loading
    }
