package com.rosyidputrar.taskify.ui.gate

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rosyidputrar.taskify.core.auth.AuthRepository
import com.rosyidputrar.taskify.core.auth.AuthState
import com.rosyidputrar.taskify.core.auth.LockManager
import com.rosyidputrar.taskify.core.domain.auth.GateStatus
import com.rosyidputrar.taskify.session.SessionCoordinator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.map
import com.rosyidputrar.taskify.bench.BenchmarkSession

/** Layar mana yang tampil: urutan gerbang sama dengan webapp (auth → MFA → database → PIN). */
sealed interface GateUi {
    data object Loading : GateUi
    data object ConfigMissing : GateUi
    data object SignedOut : GateUi
    data class Mfa(val status: GateStatus) : GateUi
    data object Preparing : GateUi
    data object Locked : GateUi
    data class Open(val displayName: String?) : GateUi
}

class GateViewModel(
    auth: AuthRepository?,
    coordinator: SessionCoordinator?,
    lock: LockManager,
    benchmark: BenchmarkSession? = null,
) : ViewModel() {
    val ui: StateFlow<GateUi> =
        if (benchmark != null) {
            // Build benchmark: tanpa server, gerbang terbuka begitu data lokal siap.
            benchmark.ready.map { if (it) GateUi.Open("Benchmark") else GateUi.Preparing }
                .stateIn(viewModelScope, SharingStarted.Eagerly, GateUi.Preparing)
        } else if (auth == null || coordinator == null) {
            MutableStateFlow(GateUi.ConfigMissing)
        } else {
            combine(auth.state, coordinator.readyUser, lock.state, coordinator.displayName) { authState, readyUser, lockState, name ->
                when (authState) {
                    AuthState.Loading -> GateUi.Loading
                    AuthState.SignedOut -> GateUi.SignedOut
                    is AuthState.SignedIn -> when {
                        authState.gate != GateStatus.Ok -> GateUi.Mfa(authState.gate)
                        readyUser != authState.userId -> GateUi.Preparing
                        lockState.locked -> GateUi.Locked
                        else -> GateUi.Open(name)
                    }
                }
            }.stateIn(viewModelScope, SharingStarted.Eagerly, GateUi.Loading)
        }
}
