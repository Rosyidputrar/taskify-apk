package com.rosyidputrar.taskify.core.media.mytube

import android.content.Context

/**
 * Robolectric tidak mendukung AndroidKeyStore, jadi `EncryptedSharedPreferences` tidak bisa
 * dibuat di tes. Alih-alih membiarkan store jatuh ke plaintext (perilaku yang justru dihapus),
 * tes menginjeksikan SharedPreferences biasa sebagai peran "secure": routing rahasia tetap
 * diuji, sedangkan perilaku fail-closed diuji terpisah lewat `securePrefsFactory = { null }`.
 */
internal const val TEST_SECURE_PREFS = "youtube_auth_secure_test"

internal fun testAuthStore(context: Context): MyTubeAuthStore =
    MyTubeAuthStore(context, securePrefs = context.getSharedPreferences(TEST_SECURE_PREFS, Context.MODE_PRIVATE))

internal fun clearTestAuthPrefs(context: Context) {
    context.getSharedPreferences(TEST_SECURE_PREFS, Context.MODE_PRIVATE).edit().clear().commit()
    context.getSharedPreferences(MyTubeAuthStore.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
}
