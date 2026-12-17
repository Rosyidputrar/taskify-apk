package com.rosyidputrar.taskify.core.domain

import com.rosyidputrar.taskify.core.domain.vault.ExternalUrlPolicy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ExternalUrlPolicyTest {
    @Test fun `http dan https dengan host boleh dibuka`() {
        assertEquals("https://github.com/org/repo", ExternalUrlPolicy.openableOrNull("https://github.com/org/repo"))
        assertEquals("HTTP://Example.com/x", ExternalUrlPolicy.openableOrNull("HTTP://Example.com/x"))
    }

    @Test fun `skema berbahaya dan ssh ditolak`() {
        listOf("intent://x", "file:///etc/passwd", "content://x", "javascript:alert(1)", "data:text/html,x", "git@github.com:org/repo.git", "https:///tanpa-host")
            .forEach { assertNull(ExternalUrlPolicy.openableOrNull(it), it) }
    }
}
