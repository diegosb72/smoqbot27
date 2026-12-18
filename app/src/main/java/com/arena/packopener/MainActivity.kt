package com.arena.packopener

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import android.view.animation.AlphaAnimation
import android.view.animation.Animation
import android.widget.Button
import android.widget.EditText
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var txtStatusGlobal: TextView
    private lateinit var txtPermAcc: TextView
    private lateinit var txtPermOverlay: TextView
    private lateinit var txtPermNotif: TextView
    private lateinit var txtPermBatt: TextView
    private lateinit var btnStartStop: Button
    private lateinit var txtBotStatus: TextView
    private lateinit var dotBot: View
    private lateinit var rgFinalAction: RadioGroup
    private lateinit var swContinuous: Switch
    private lateinit var etCoinReserve: EditText
    private lateinit var etMaxPacks: EditText
    private lateinit var rgSpeed: RadioGroup
    private lateinit var swAutoPick: Switch
    private lateinit var swPickSafe: Switch
    private lateinit var etPriorityPlayers: EditText
    private lateinit var etTargetName: EditText
    private lateinit var etTargetRating: EditText

    private val pulse = AlphaAnimation(1f, 0.35f).apply {
        duration = 900
        repeatMode = Animation.REVERSE
        repeatCount = Animation.INFINITE
    }

    private val uiHandler = Handler(Looper.getMainLooper())
    private val uiTicker = object : Runnable {
        override fun run() {
            refresh()
            uiHandler.postDelayed(this, 1500)
        }
    }

    private val captureLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            val data = res.data
            if (res.resultCode == RESULT_OK && data != null) {
                val i = Intent(this, CaptureService::class.java)
                    .putExtra(CaptureService.EXTRA_RESULT_CODE, res.resultCode)
                    .putExtra(CaptureService.EXTRA_RESULT_DATA, data)
                ContextCompat.startForegroundService(this, i)
                Toast.makeText(this, "Bot iniciado", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Permiso de captura denegado", Toast.LENGTH_SHORT).show()
            }
            refresh()
        }

    private val notifLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        // quita el splash de lanzamiento una vez iniciada la actividad
        setTheme(R.style.Theme_PackOpener)
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        setContentView(R.layout.activity_main)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        txtStatusGlobal = findViewById(R.id.txtStatusGlobal)
        txtPermAcc = findViewById(R.id.txtPermAcc)
        txtPermOverlay = findViewById(R.id.txtPermOverlay)
        txtPermNotif = findViewById(R.id.txtPermNotif)
        txtPermBatt = findViewById(R.id.txtPermBatt)
        btnStartStop = findViewById(R.id.btnStartStop)
        txtBotStatus = findViewById(R.id.txtBotStatus)
        dotBot = findViewById(R.id.dotBot)
        rgFinalAction = findViewById(R.id.rgFinalAction)
        swContinuous = findViewById(R.id.swContinuous)
        etCoinReserve = findViewById(R.id.etCoinReserve)
        etMaxPacks = findViewById(R.id.etMaxPacks)
        rgSpeed = findViewById(R.id.rgSpeed)
        swAutoPick = findViewById(R.id.swAutoPick)
        swPickSafe = findViewById(R.id.swPickSafe)
        etPriorityPlayers = findViewById(R.id.etPriorityPlayers)
        etTargetName = findViewById(R.id.etTargetName)
        etTargetRating = findViewById(R.id.etTargetRating)

        // cargar ajustes
        when (Prefs.finalAction) {
            Prefs.ACTION_SELL_ALL -> findViewById<RadioButton>(R.id.rbSellAll).isChecked = true
            Prefs.ACTION_SELL_DUPES -> findViewById<RadioButton>(R.id.rbSellDupes).isChecked = true
            else -> findViewById<RadioButton>(R.id.rbSaveAll).isChecked = true
        }
        swContinuous.isChecked = Prefs.continuous
        etCoinReserve.setText(Prefs.coinReserve.toString())
        etMaxPacks.setText(Prefs.maxPacks.toString())
        when (Prefs.speed) {
            0 -> findViewById<RadioButton>(R.id.rbSpeedSlow).isChecked = true
            2 -> findViewById<RadioButton>(R.id.rbSpeedFast).isChecked = true
            else -> findViewById<RadioButton>(R.id.rbSpeedNormal).isChecked = true
        }
        swAutoPick.isChecked = Prefs.autoPick
        swPickSafe.isChecked = Prefs.pickSafeMode
        etPriorityPlayers.setText(Prefs.priorityPlayers)
        etTargetName.setText(Prefs.targetName)
        etTargetRating.setText(if (Prefs.targetRating == 0) "" else Prefs.targetRating.toString())

        findViewById<Button>(R.id.btnPermAcc).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        findViewById<Button>(R.id.btnPermOverlay).setOnClickListener {
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
            } catch (t: Throwable) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
            }
        }
        findViewById<Button>(R.id.btnPermNotif).setOnClickListener {
            if (hasNotifPermission()) {
                Toast.makeText(this, "Las notificaciones ya están permitidas", Toast.LENGTH_SHORT).show()
            } else {
                notifLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        findViewById<Button>(R.id.btnPermBatt).setOnClickListener {
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:$packageName")
                    )
                )
            } catch (t: Throwable) {
                try {
                    startActivity(Intent("android.settings.IGNORE_BATTERY_OPTIMIZATIONS_SETTINGS"))
                } catch (t2: Throwable) {
                    startActivity(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
                }
            }
        }

        btnStartStop.setOnClickListener {
            if (CaptureService.isRunning) {
                startService(
                    Intent(this, CaptureService::class.java).setAction(CaptureService.ACTION_STOP)
                )
            } else {
                if (!saveSettings()) return@setOnClickListener
                when {
                    !TapService.isRunning() -> {
                        Toast.makeText(
                            this,
                            "Activa primero «Toque automático PackOpener» en accesibilidad",
                            Toast.LENGTH_LONG
                        ).show()
                        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }
                    !Settings.canDrawOverlays(this) -> {
                        Toast.makeText(
                            this,
                            "Falta el permiso de superposición",
                            Toast.LENGTH_LONG
                        ).show()
                        startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:$packageName")
                            )
                        )
                    }
                    else -> {
                        if (!hasNotifPermission()) {
                            notifLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        }
                        val pm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                        captureLauncher.launch(pm.createScreenCaptureIntent())
                    }
                }
            }
        }

        refresh()
    }

    override fun onResume() {
        super.onResume()
        refresh()
        uiHandler.postDelayed(uiTicker, 1500)
    }

    override fun onPause() {
        uiHandler.removeCallbacks(uiTicker)
        super.onPause()
    }

    private fun saveSettings(): Boolean {
        val targetName = etTargetName.text.toString().trim()
        val targetRatingText = etTargetRating.text.toString().trim()
        val targetRating = targetRatingText.toIntOrNull()
        if ((targetName.isNotEmpty() || targetRatingText.isNotEmpty()) &&
            (targetName.length < 3 || targetRating == null || targetRating !in 40..99)) {
            Toast.makeText(this, "Escribe un nombre de al menos 3 letras y una media entre 40 y 99, o deja ambos campos vacíos", Toast.LENGTH_LONG).show()
            return false
        }
        Prefs.targetName = targetName
        Prefs.targetRating = targetRating ?: 0
        Prefs.finalAction = when (rgFinalAction.checkedRadioButtonId) {
            R.id.rbSellAll -> Prefs.ACTION_SELL_ALL
            R.id.rbSellDupes -> Prefs.ACTION_SELL_DUPES
            else -> Prefs.ACTION_SAVE_ALL
        }
        Prefs.continuous = swContinuous.isChecked
        Prefs.coinReserve = etCoinReserve.text.toString().replace(".", "").replace(",", "")
            .toLongOrNull() ?: 50_000_000L
        Prefs.maxPacks = etMaxPacks.text.toString().toIntOrNull() ?: 50
        Prefs.speed = when (rgSpeed.checkedRadioButtonId) {
            R.id.rbSpeedSlow -> 0
            R.id.rbSpeedFast -> 2
            else -> 1
        }
        Prefs.autoPick = swAutoPick.isChecked
        Prefs.pickSafeMode = swPickSafe.isChecked
        Prefs.priorityPlayers = etPriorityPlayers.text.toString()
        return true
    }

    private fun hasNotifPermission(): Boolean {
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        return mgr.areNotificationsEnabled()
    }

    private fun hasBatteryPermission(): Boolean {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun mark(tv: TextView, ok: Boolean, label: String) {
        tv.text = (if (ok) "✓  " else "!  ") + label
        tv.setTextColor(
            ContextCompat.getColor(this, if (ok) R.color.green else R.color.amber)
        )
    }

    private fun refresh() {
        val acc = TapService.isRunning()
        val overlay = Settings.canDrawOverlays(this)
        val notif = hasNotifPermission()
        val batt = hasBatteryPermission()

        mark(txtPermAcc, acc, "Accesibilidad (toque automático)")
        mark(txtPermOverlay, overlay, "Superponer sobre otras apps")
        mark(txtPermNotif, notif, "Notificaciones")
        mark(txtPermBatt, batt, "Batería sin restricciones")

        val running = CaptureService.isRunning
        btnStartStop.text = if (running) "Detener bot" else "Iniciar bot"
        txtBotStatus.text = if (running) "Bot: " + CaptureService.statusText else "Bot parado."

        // LED de estado con pulso cuando trabaja
        if (running) {
            dotBot.setBackgroundResource(R.drawable.dot_green)
            if (dotBot.animation == null) dotBot.startAnimation(pulse)
        } else {
            dotBot.clearAnimation()
            dotBot.setBackgroundResource(R.drawable.dot_red)
        }

        txtStatusGlobal.text = if (acc && overlay && notif && batt) {
            "Permisos configurados"
        } else {
            "Revisa los permisos más abajo"
        }
    }
}
