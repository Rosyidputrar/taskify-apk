package com.rosyidputrar.taskify

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.rosyidputrar.taskify.core.auth.LockManager
import com.rosyidputrar.taskify.core.designsystem.component.LocalHapticsEnabled
import com.rosyidputrar.taskify.core.designsystem.component.Messenger
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.designsystem.theme.isDark
import com.rosyidputrar.taskify.core.reminders.ReminderNotifier
import com.rosyidputrar.taskify.data.AppPreferences
import com.rosyidputrar.taskify.feature.auth.LockScreen
import com.rosyidputrar.taskify.feature.auth.LoginScreen
import com.rosyidputrar.taskify.feature.auth.MfaScreen
import com.rosyidputrar.taskify.ui.gate.ConfigMissingScreen
import com.rosyidputrar.taskify.ui.gate.GateHost
import com.rosyidputrar.taskify.ui.gate.GateUi
import com.rosyidputrar.taskify.ui.gate.GateViewModel
import com.rosyidputrar.taskify.ui.gate.PreparingScreen
import com.rosyidputrar.taskify.ui.gate.RecentsPrivacy
import com.rosyidputrar.taskify.ui.gate.SignedOutGate
import com.rosyidputrar.taskify.ui.gate.SigningOutScreen
import com.rosyidputrar.taskify.ui.gate.StalledScreen
import com.rosyidputrar.taskify.ui.shell.AppEvent
import com.rosyidputrar.taskify.ui.shell.AppEvents
import com.rosyidputrar.taskify.ui.shell.AppViewModel
import com.rosyidputrar.taskify.ui.shell.PendingDestination
import com.rosyidputrar.taskify.ui.shell.TaskifyApp
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel

/** FragmentActivity (turunan ComponentActivity): syarat dialog BiometricPrompt untuk Sandi. */
class MainActivity : FragmentActivity() {
    private val appViewModel: AppViewModel by viewModel()
    private val gateViewModel: GateViewModel by viewModel()
    private val appearance: com.rosyidputrar.taskify.data.AppPreferences by inject()
    private val messenger: Messenger by inject()
    private val shareInbox: com.rosyidputrar.taskify.ui.share.ShareInbox by inject()
    private val lock: LockManager by inject()
    private val focus: com.rosyidputrar.taskify.focus.FocusController by inject()
    private val coordinator: com.rosyidputrar.taskify.session.SessionCoordinator by inject()
    private val recents = RecentsPrivacy(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        // Splash tetap tampil sampai tema & status login terbaca → tidak ada kedipan layar masuk.
        // Ada batas waktu: splash tidak boleh menjadi layar beku tanpa pesan selamanya — setelah
        // gerbang melaporkan macet (atau 5 dtk), layar gerbang tampil dengan jalan keluar.
        val splashStarted = android.os.SystemClock.elapsedRealtime()
        splash.setKeepOnScreenCondition {
            (appViewModel.state.value == null || gateViewModel.ui.value == GateUi.Loading) &&
                android.os.SystemClock.elapsedRealtime() - splashStarted < 5_000
        }
        enableEdgeToEdge()
        // Ikon status/nav bar & latar jendela mengikuti tema APLIKASI (cermin sinkron), bukan
        // uiMode sistem — pengguna tema Gelap di HP terang sebelumnya mendapat ikon gelap di atas
        // latar gelap. Nilai tepatnya diperbarui lagi dari Compose (lihat AppGate).
        val systemDark =
            (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
        val firstDark = appearance.darkNow(systemDark)
        applyChrome(firstDark, if (firstDark) 0xFF121518.toInt() else 0xFFF3EEE4.toInt())
        if (savedInstanceState == null) handleIntent(intent)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.CREATED) {
                lock.state
                    .map { it.config != null }
                    .distinctUntilChanged()
                    .collect { recents.setHidden(it) }
            }
        }
        // Kotak masuk Bagikan hanya untuk sesi yang terbuka. Saat aplikasi terkunci, isi + salinan
        // berkas di cache dibuang supaya tidak muncul lagi setelah PIN dibuka.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.CREATED) {
                var wasLocked: Boolean? = null
                lock.state.map { it.locked }.distinctUntilChanged().collect { locked ->
                    if (wasLocked == false && locked) shareInbox.clear()
                    wasLocked = locked
                }
            }
        }

        setContent {
            val prefs by appViewModel.state.collectAsStateWithLifecycle()
            val gate by gateViewModel.ui.collectAsStateWithLifecycle()
            val snapshot = prefs
            if (snapshot == null) {
                // Preferensi belum terbaca: indikator, bukan layar kosong (splash sudah dilepas
                // setelah 5 dtk; DataStore yang lambat tidak boleh terlihat seperti aplikasi mati).
                TaskifyTheme(darkTheme = androidx.compose.foundation.isSystemInDarkTheme()) { AppLoading() }
            } else {
                CompositionLocalProvider(LocalHapticsEnabled provides snapshot.haptics) {
                    TaskifyTheme(darkTheme = snapshot.themeMode.isDark(), spec = snapshot.theme) {
                        AppGate(gate, snapshot)
                    }
                }
            }
        }
    }

    /** Indikator netral selama tema/gerbang belum siap (dipakai juga untuk GateUi.Loading). */
    @Composable
    private fun AppLoading() {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                com.rosyidputrar.taskify.core.designsystem.component
                    .TaskifyLoadingIndicator(size = 48.dp)
            }
        }
    }

    @Composable
    private fun AppGate(
        gate: GateUi,
        snapshot: AppPreferences.Snapshot,
    ) {
        var preview by rememberSaveable { mutableStateOf(false) }
        // Bagikan yang ditolak saat gerbang masih tertutup: tampilkan pesannya begitu app terbuka.
        // Beri shell satu frame untuk memasang kolektor snackbar sebelum pesan dikirim.
        LaunchedEffect(gate) {
            if (gate is GateUi.Open) {
                kotlinx.coroutines.delay(150)
                shareInbox.consumeRejection()?.let { messenger.show(it) }
            }
        }
        // Warna nyata tema (termasuk palet kustom) → ikon sistem & latar jendela ikut tema,
        // berlaku juga saat pengguna mengganti Terang/Gelap tanpa restart.
        val scheme = MaterialTheme.colorScheme
        val isDark = snapshot.themeMode.isDark()
        SideEffect {
            appearance.rememberDark(isDark)
            applyChrome(isDark, scheme.background.toArgb())
        }
        val shell: @Composable (String?) -> Unit = { name ->
            TaskifyApp(
                preferences = snapshot,
                displayName = name,
                messages = messenger.messages,
                onThemeModeChange = appViewModel::setThemeMode,
                onPinnedModuleChange = appViewModel::setPinnedModule,
                onHapticsChange = appViewModel::setHaptics,
                onThemeChange = appViewModel::setTheme,
            )
        }
        GateHost(gate, shell = shell, gateScreen = { target ->
            when (target) {
                GateUi.Loading -> AppLoading()
                GateUi.LoadingStalled ->
                    StalledScreen(
                        onRetry = { gateViewModel.retry() },
                        onSignOut = { coordinator.requestLogout() },
                    )
                GateUi.ConfigMissing -> if (preview) shell(null) else ConfigMissingScreen(onPreview = { preview = true })
                GateUi.SignedOut -> {
                    val failure by coordinator.logoutFailure.collectAsStateWithLifecycle()
                    SignedOutGate(failure = failure, onDismissFailure = coordinator::dismissLogoutFailure) {
                        LoginScreen(helpUrl = AppConfig.publicWebOrigin.takeIf { it.isNotBlank() })
                    }
                }
                GateUi.SigningOut -> SigningOutScreen()
                is GateUi.Mfa -> MfaScreen(target.status, onSignOut = { coordinator.requestLogout() })
                GateUi.Preparing -> {
                    val prepareError by coordinator.prepareError.collectAsStateWithLifecycle()
                    PreparingScreen(prepareError, onRetry = { coordinator.retryPrepare() }, onSignOut = { coordinator.requestLogout() })
                }
                GateUi.Locked -> LockScreen(onExit = { coordinator.requestLogout() })
                is GateUi.Open -> Unit // ditangani GateHost
            }
        })
    }

    override fun onPause() {
        recents.onPause()
        super.onPause()
    }

    /**
     * Ikon status/nav bar + latar jendela (splash, rotasi, saat shell belum tampil) mengikuti
     * tema Taskify. Dipanggil sinkron sebelum Compose hidup lalu diperbarui dari Compose.
     */
    private fun applyChrome(
        dark: Boolean,
        background: Int,
    ) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(background))
    }

    override fun onResume() {
        super.onResume()
        recents.onResume()
        // Fase Mode Fokus yang habis selagi proses mati (alarm terlewat) disusulkan diam-diam.
        lifecycleScope.launch { focus.catchUp(alert = false) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /**
     * Kirim tujuan eksternal ke shell. Saat gerbang (login/PIN/MFA) tertutup, simpan SATU tujuan
     * terakhir di [PendingDestination] — bukan di antrean akun yang dibersihkan [GateHost] —
     * supaya bisa diputar ulang setelah [GateUi.Open].
     */
    private fun dispatch(event: AppEvent) {
        if (gateViewModel.ui.value is GateUi.Open) AppEvents.send(event) else PendingDestination.store(event)
    }

    private fun handleIntent(intent: Intent?) {
        when (intent?.action) {
            ACTION_CAPTURE -> dispatch(AppEvent.OpenCapture())
            ACTION_SEARCH -> dispatch(AppEvent.OpenSpotlight)
            ACTION_CALENDAR -> dispatch(AppEvent.OpenCalendar())
            ACTION_FOCUS -> dispatch(AppEvent.OpenFocus())
            Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE -> {
                // Salin isi selagi izin baca dari aplikasi pengirim masih berlaku, lalu buka layar Bagikan.
                lifecycleScope.launch {
                    if (shareInbox.receive(intent)) {
                        dispatch(AppEvent.OpenShare)
                    } else if (gateViewModel.ui.value is GateUi.Open) {
                        // Saat masih terkunci pesan disimpan; AppGate menampilkannya setelah terbuka.
                        shareInbox.consumeRejection()?.let { messenger.show(it) }
                    }
                }
            }
            com.rosyidputrar.taskify.widget.ModuleShortcuts.ACTION_OPEN_MODULE -> {
                val shortcuts = com.rosyidputrar.taskify.widget.ModuleShortcuts
                val module = shortcuts.moduleOf(intent)
                if (module == com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule.Notifications &&
                    shortcuts.openDraftsOf(intent)
                ) {
                    dispatch(AppEvent.OpenNotificationDrafts)
                } else {
                    module?.let { dispatch(AppEvent.OpenModule(it)) }
                }
            }
            ReminderNotifier.ACTION_OPEN_TASK ->
                intent
                    .getStringExtra(
                        ReminderNotifier.EXTRA_TASK_ID,
                    )?.let { dispatch(AppEvent.OpenTask(it)) }
            com.rosyidputrar.taskify.widget.EntityShortcuts.ACTION_OPEN_ENTITY ->
                com.rosyidputrar.taskify.widget.EntityShortcuts.entityOf(intent)?.let { (type, id) ->
                    dispatch(AppEvent.OpenEntity(type, id))
                }
            // A5: tautan taskify://task|note|journal (lihat navDeepLink di TaskifyApp).
            // Dilewatkan gerbang supaya login/PIN yang masih tertutup tetap menahannya, bukan
            // membuangnya.
            Intent.ACTION_VIEW ->
                intent.data?.let { uri ->
                    com.rosyidputrar.taskify.navigation
                        .parseTaskifyDeepLink(uri)
                        ?.let { dispatch(it) }
                }
        }
    }

    /** Ctrl/⌘ + K dari keyboard fisik (tablet, Chromebook, DeX) membuka Spotlight di layar mana pun. */
    // Supresi terarah: memanggil super.dispatchKeyEvent dari override adalah
    // pola yang didokumentasikan (tombol selain Ctrl/⌘+K harus diteruskan ke
    // hierarki Activity); RestrictedApi di sini false positive karena
    // dispatchKeyEvent adalah API publik Activity yang di-override.
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN &&
            event.keyCode == KeyEvent.KEYCODE_K &&
            (event.isCtrlPressed || event.isMetaPressed)
        ) {
            AppEvents.send(AppEvent.OpenSpotlight)
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    companion object {
        const val ACTION_CAPTURE = "com.rosyidputrar.taskify.action.CAPTURE"
        const val ACTION_SEARCH = "com.rosyidputrar.taskify.action.SEARCH"
        const val ACTION_CALENDAR = "com.rosyidputrar.taskify.action.CALENDAR"
        const val ACTION_FOCUS = "com.rosyidputrar.taskify.action.FOCUS"
    }
}
