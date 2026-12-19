package com.asistan.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/** İzinleri ve servisleri tek ekranda açıp kapatma / durumunu görme ekranı. */
class SetupActivity : AppCompatActivity() {

    private class Row(val status: TextView, val check: () -> Boolean)

    private val rows = ArrayList<Row>()
    private lateinit var faceButton: Button

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh() }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun col(id: Int) = ContextCompat.getColor(this, id)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(28))
        }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(col(R.color.bg))
            isFillViewport = true
            addView(box)
        }
        setContentView(scroll)

        box.addView(text("Kurulum ve izinler", 22f, R.color.text, true))
        box.addView(
            text(
                "Asistanın arka planda çalışıp telefonu kontrol edebilmesi için aşağıdakileri aç. " +
                    "Her satırın yanındaki ✅ açık, ❌ kapalı demektir.",
                13f, R.color.text_muted, false
            ).apply { setPadding(0, dp(4), 0, dp(12)) }
        )

        addRow(box, "Mikrofon, rehber, SMS, arama, bildirim izinleri",
            "Sesle konuşma, kişiye mesaj/arama için.",
            { runtimePerms().all { granted(it) } },
            {
                val missing = runtimePerms().filter { !granted(it) }
                if (missing.isNotEmpty()) permLauncher.launch(missing.toTypedArray())
            })

        addRow(box, "Diğer uygulamaların üzerinde göster",
            "Ekrandaki yüzün görünmesi için.",
            { Settings.canDrawOverlays(this) },
            {
                startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                )
            })

        addRow(box, "Erişilebilirlik servisi (telefonu kontrol)",
            "Ekranı okuma, dokunma, yazma, kaydırma, geri/ana ekran. Listeden \"Asistan\"ı seç ve aç.",
            { AsistanAccessibility.isEnabled(this) },
            { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })

        addRow(box, "Bildirim erişimi",
            "WhatsApp/Telegram/Instagram mesajlarını görmek ve cevaplamak için.",
            { NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName) },
            { startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")) })

        addRow(box, "Sistem ayarlarını değiştirme",
            "Ekran parlaklığını ayarlamak için (isteğe bağlı).",
            { Settings.System.canWrite(this) },
            {
                startActivity(
                    Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName"))
                )
            })

        addRow(box, "Pil kısıtlamasını kaldır",
            "Arka planda kapanmaması için önerilir.",
            {
                val pm = getSystemService(PowerManager::class.java)
                pm?.isIgnoringBatteryOptimizations(packageName) == true
            },
            {
                try {
                    startActivity(
                        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
                    )
                } catch (e: Exception) {
                    startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }
            })

        box.addView(
            text(
                "Önemli (Android 13 ve üstü): Erişilebilirlik veya Bildirim erişimi seçeneği gri/kilitliyse " +
                    "\"Uygulama bilgisi\" ekranına gir, sağ üstteki ⋮ menüsünden \"Kısıtlanmış ayarlara izin ver\"i seç, " +
                    "sonra tekrar dene. APK'yı dışarıdan kurduğun için Android bunu ister.",
                12f, R.color.accent, false
            ).apply { setPadding(0, dp(14), 0, dp(6)) }
        )
        box.addView(button("Uygulama bilgisi ekranını aç") {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
            )
        })

        faceButton = button("Yüzü başlat") { toggleFace() }
        box.addView(faceButton)
    }

    private fun runtimePerms(): List<String> {
        val l = arrayListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.SEND_SMS,
            Manifest.permission.READ_SMS,
            Manifest.permission.RECEIVE_SMS
        )
        if (Build.VERSION.SDK_INT >= 33) l.add(Manifest.permission.POST_NOTIFICATIONS)
        return l
    }

    private fun granted(p: String) =
        ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun toggleFace() {
        if (FaceService.running) {
            FaceService.stop(this)
        } else {
            if (!Settings.canDrawOverlays(this) || !granted(Manifest.permission.RECORD_AUDIO)) {
                android.widget.Toast.makeText(
                    this, "Önce mikrofon izni ve 'üzerinde göster' iznini ver.", android.widget.Toast.LENGTH_LONG
                ).show()
                return
            }
            FaceService.start(this)
        }
        faceButton.postDelayed({ refresh() }, 400)
    }

    private fun text(t: String, size: Float, color: Int, bold: Boolean) = TextView(this).apply {
        text = t
        textSize = size
        setTextColor(col(color))
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { onClick() }
    }

    private fun addRow(
        box: LinearLayout, title: String, desc: String,
        check: () -> Boolean, action: () -> Unit
    ) {
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        val status = TextView(this).apply {
            textSize = 20f
            setPadding(0, 0, dp(10), 0)
        }
        val col1 = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col1.addView(text(title, 14f, R.color.text, true))
        col1.addView(text(desc, 12f, R.color.text_muted, false))
        line.addView(status)
        line.addView(col1, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        box.addView(line)
        box.addView(button("Aç / izin ver") { action() })
        rows.add(Row(status, check))
    }

    private fun refresh() {
        rows.forEach { it.status.text = if (it.check()) "✅" else "❌" }
        faceButton.text = if (FaceService.running) "Yüzü kapat" else "Yüzü başlat"
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }
}
