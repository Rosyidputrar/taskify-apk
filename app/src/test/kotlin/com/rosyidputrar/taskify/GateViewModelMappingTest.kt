package com.rosyidputrar.taskify

import com.rosyidputrar.taskify.core.auth.AuthState
import com.rosyidputrar.taskify.core.domain.auth.GateStatus
import com.rosyidputrar.taskify.ui.gate.GateUi
import com.rosyidputrar.taskify.ui.gate.gateUiFor
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * Pemetaan status gerbang (termasuk status keluar) tanpa repository — status keluar harus
 * menang atas status auth apa pun supaya layar "Keluar & menghapus data…" tidak terlewat.
 */
class GateViewModelMappingTest {
    private val open = AuthState.SignedIn("u1", "a@b.c", GateStatus.Ok)

    @Test fun signingOutWinsOverEveryAuthState() {
        assertEquals(GateUi.SigningOut, gateUiFor(AuthState.Loading, null, false, null, false, signingOut = true))
        assertEquals(GateUi.SigningOut, gateUiFor(AuthState.SignedOut, null, false, null, false, signingOut = true))
        assertEquals(GateUi.SigningOut, gateUiFor(open, "u1", false, "Rosyid", false, signingOut = true))
    }

    @Test fun loadingStallsAfterTimeout() {
        assertEquals(GateUi.Loading, gateUiFor(AuthState.Loading, null, false, null, stalled = false, signingOut = false))
        assertEquals(GateUi.LoadingStalled, gateUiFor(AuthState.Loading, null, false, null, stalled = true, signingOut = false))
    }

    @Test fun signedOutShowsLogin() {
        assertEquals(GateUi.SignedOut, gateUiFor(AuthState.SignedOut, null, false, null, false, signingOut = false))
    }

    @Test fun mfaComesBeforePreparingAndLock() {
        assertEquals(
            GateUi.Mfa(GateStatus.Enroll),
            gateUiFor(open.copy(gate = GateStatus.Enroll), "u1", false, null, false, signingOut = false),
        )
        assertEquals(
            GateUi.Mfa(GateStatus.Reverify),
            gateUiFor(open.copy(gate = GateStatus.Reverify), "u1", true, null, false, signingOut = false),
        )
    }

    @Test fun preparingUntilDatabaseReadyForUser() {
        assertEquals(GateUi.Preparing, gateUiFor(open, null, false, null, false, signingOut = false))
        assertEquals(GateUi.Preparing, gateUiFor(open, "akun-lain", false, null, false, signingOut = false))
    }

    @Test fun lockThenOpen() {
        assertEquals(GateUi.Locked, gateUiFor(open, "u1", true, null, false, signingOut = false))
        assertIs<GateUi.Open>(gateUiFor(open, "u1", false, "Rosyid", false, signingOut = false))
        assertEquals(GateUi.Open("Rosyid"), gateUiFor(open, "u1", false, "Rosyid", false, signingOut = false))
    }
}
