package com.rosyidputrar.taskify.widget

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * WidgetUpdater hanya boleh mengamati database saat ada widget terpasang. Tes ini menjaga
 * gerbang keberadaan widget (tanpa memasang widget sungguhan) dan query AppWidgetManager.
 */
@RunWith(AndroidJUnit4::class)
class WidgetPresenceTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test fun noWidgetsMeansNoObservers() {
        assertFalse(WidgetPresence.anyInstalled(IntArray(0), IntArray(0)))
        assertFalse(WidgetPresence.refresh(context))
        assertFalse(WidgetPresence.active.value)
    }

    @Test fun eitherWidgetKeepsObserversAlive() {
        assertTrue(WidgetPresence.anyInstalled(intArrayOf(7), IntArray(0)))
        assertTrue(WidgetPresence.anyInstalled(IntArray(0), intArrayOf(9)))
        assertTrue(WidgetPresence.anyInstalled(intArrayOf(1), intArrayOf(2)))
    }
}
