package com.rosyidputrar.taskify

import com.rosyidputrar.taskify.ui.settings.contextRemindersNeedPermission
import org.junit.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** P2: pengingat kontekstual yang menyala tanpa izin harus memunculkan status "butuh izin". */
class ContextReminderPermissionTest {
    @Test fun warnsOnlyWhenSomethingIsOnAndPermissionMissing() {
        assertTrue(contextRemindersNeedPermission(bills = true, budgets = false, journal = false, canPost = false))
        assertTrue(contextRemindersNeedPermission(bills = false, budgets = false, journal = true, canPost = false))
        assertFalse(contextRemindersNeedPermission(bills = true, budgets = true, journal = true, canPost = true))
        assertFalse(contextRemindersNeedPermission(bills = false, budgets = false, journal = false, canPost = false))
    }
}
