package id.rosyid.islandtest

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var statusView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 64, 48, 64)
        }
        root.addView(TextView(this).apply {
            text = "Hyper Island Test"
            textSize = 26f
            setTextColor(Color.WHITE)
        })
        statusView = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.LTGRAY)
            setPadding(0, 24, 0, 32)
        }
        root.addView(statusView)

        root.addView(sectionLabel("Timer"))
        root.addView(button("Timer 1 menit") { startServiceAction(IslandService.ACTION_TIMER_START, 1) })
        root.addView(button("Timer 20 menit") { startServiceAction(IslandService.ACTION_TIMER_START, 20) })
        root.addView(button("Batalkan timer") { startServiceAction(IslandService.ACTION_TIMER_CANCEL) })

        root.addView(sectionLabel("Radio"))
        root.addView(button("Putar radio") { startServiceAction(IslandService.ACTION_RADIO_PLAY) })
        root.addView(button("Jeda radio") { startServiceAction(IslandService.ACTION_RADIO_PAUSE) })
        root.addView(button("Berhenti radio") { startServiceAction(IslandService.ACTION_RADIO_STOP) })

        root.addView(sectionLabel("AI Agent"))
        root.addView(button("Agent: kerjakan tugas untukku") {
            startAgent("Mengerjakan tugas untukmu")
        })
        root.addView(button("Agent: riset dan buat laporan") {
            startAgent("Riset dan buat laporan")
        })
        root.addView(button("Agent: perbaiki bug di kode") {
            startAgent("Memperbaiki bug di kode")
        })
        root.addView(button("Batalkan agent") { startServiceAction(IslandService.ACTION_AGENT_CANCEL) })

        root.addView(sectionLabel("Izin"))
        root.addView(button("Buka setting notifikasi aplikasi") {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            startActivity(intent)
        })
        root.addView(button("Buka info aplikasi") {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(Uri.parse("package:$packageName")),
            )
        })
        root.addView(TextView(this).apply {
            text = "Setelah timer/radio jalan, tekan Home. Island seharusnya muncul " +
                "di sekitar kamera depan. Kalau tidak, cek toggle Focus notifications / " +
                "HyperIsland + floating + tampil di status bar untuk aplikasi ini."
            textSize = 13f
            setTextColor(Color.GRAY)
            setPadding(0, 32, 0, 0)
        })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.rgb(18, 18, 20))
            addView(root)
        })
        refreshStatus()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun refreshStatus() {
        val canFocus = Focus.canShowFocus(this)
        val islandProp = Focus.islandFeatureProp()
        val notifGranted = Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        statusView.text = buildString {
            appendLine("Perangkat: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("persist.sys.feature.island: ${islandProp ?: "(tidak ada)"}")
            appendLine("canShowFocus: ${canFocus?.toString() ?: "tidak diketahui"}")
            appendLine("Izin notifikasi: ${if (notifGranted) "diberikan" else "BELUM diberikan"}")
        }
    }

    private fun sectionLabel(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 17f
        setTextColor(Color.WHITE)
        setPadding(0, 40, 0, 12)
    }

    private fun button(text: String, onClick: () -> Unit): Button = Button(this).apply {
        this.text = text
        gravity = Gravity.CENTER
        setOnClickListener { onClick() }
    }

    private fun startAgent(task: String) {
        val intent = Intent(this, IslandService::class.java)
            .setAction(IslandService.ACTION_AGENT_START)
            .putExtra(IslandService.EXTRA_TASK, task)
        startForegroundService(intent)
    }

    private fun startServiceAction(action: String, minutes: Long? = null) {
        val intent = Intent(this, IslandService::class.java).setAction(action)
        if (minutes != null) intent.putExtra(IslandService.EXTRA_MINUTES, minutes)
        startForegroundService(intent)
    }
}
