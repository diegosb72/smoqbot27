package com.arena.packopener

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import java.util.Random as JRandom

/**
 * Servicio en primer plano con captura de pantalla (MediaProjection).
 * Bucle: captura -> OCR -> decisión -> toque. Repite hasta parar.
 *
 * Tras un toque de SKIP (o de OK en el bonus) programa un TOQUE EXTRA a los
 * ~0,3 s en la MISMA ZONA del SKIP: sirve para pasar de la carta final a la
 * pantalla de SAVE ALL. Se cancela si hay un botón real en pantalla.
 */
class CaptureService : Service() {

    companion object {
        const val EXTRA_RESULT_CODE = "rc"
        const val EXTRA_RESULT_DATA = "rd"
        const val ACTION_STOP = "com.arena.packopener.STOP"
        const val CHANNEL_ID = "packbot"
        const val ALERT_CHANNEL_ID = "packbot_player_alert"

        @Volatile
        var isRunning = false

        @Volatile
        var statusText = "Parado."
    }

    private val handler = Handler(Looper.getMainLooper())
    private var projection: MediaProjection? = null
    private var imageReader: ImageReader? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var overlay: OverlayController? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private lateinit var brain: BotBrain
    private var realW = 0
    private var realH = 0

    @Volatile
    private var active = true

    @Volatile
    private var busy = false

    @Volatile
    private var stopping = false

    private var lastItems: List<OcrItem>? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        Prefs.init(this)
        android.util.Log.i("PackCapture", "Service created")
        brain = BotBrain {
            BotBrain.BotConfig(
                finalAction = Prefs.finalAction,
                continuous = Prefs.continuous,
                coinReserve = Prefs.coinReserve,
                maxPacks = Prefs.maxPacks,
                maxMinutes = Prefs.maxMinutes,
                autoPick = Prefs.autoPick,
                pickSafeMode = Prefs.pickSafeMode,
                priorityNames = Prefs.priorityNamesList(),
                targetName = Prefs.targetName,
                targetRating = Prefs.targetRating
            )
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel()
        val notif = buildNotification("Activo — abriendo sobres")
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        else 0
        ServiceCompat.startForeground(this, 1, notif, type)

        if (intent?.action == ACTION_STOP) {
            stopEverything("Detenido por el usuario")
            return START_NOT_STICKY
        }

        val rc = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val rd: Intent? = if (Build.VERSION.SDK_INT >= 33)
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        else
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)

        if (rd == null || rc != Activity.RESULT_OK) {
            stopEverything("Sin permiso de captura de pantalla")
            return START_NOT_STICKY
        }
        if (projection == null) startCapture(rc, rd)
        return START_NOT_STICKY
    }

    private fun startCapture(rc: Int, rd: Intent) {
        val pm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val proj = try {
            pm.getMediaProjection(rc, rd)
        } catch (t: Throwable) {
            null
        }
        if (proj == null) {
            stopEverything("No se pudo iniciar la captura")
            return
        }
        projection = proj

        val size = Point()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealSize(size)
        realW = size.x
        realH = size.y

        proj.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                handler.post { stopEverything("Captura finalizada por Android") }
            }
        }, handler)

        val reader = ImageReader.newInstance(realW, realH, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        virtualDisplay = proj.createVirtualDisplay(
            "packbot",
            realW,
            realH,
            resources.displayMetrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            handler
        )

        brain.reset(System.currentTimeMillis())

        overlay = OverlayController(this, object : OverlayController.Callbacks {
            override fun onTogglePause() {
                active = !active
                if (active) brain.resumed(System.currentTimeMillis())
                overlay?.setPaused(!active)
                setStatus(if (active) "Activo." else "Pausado.")
                overlay?.setStatus(if (active) "Activo" else "Pausado")
            }

            override fun onClose() {
                stopEverything("Detenido desde el panel")
            }
        })
        overlay?.show()

        try {
            val pm2 = getSystemService(POWER_SERVICE) as PowerManager
            wakeLock = pm2.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "packbot:run").apply {
                acquire(3 * 60 * 60 * 1000L)
            }
        } catch (_: Throwable) {
        }

        active = true
        android.util.Log.i("PackCapture", "Capturing display ${realW}x${realH}")
        setStatus("Analizando pantalla…")
        handler.post(cycle)
    }

    private val cycle = object : Runnable {
        override fun run() {
            if (stopping) return
            if (active && !busy) captureOnce()
            handler.postDelayed(this, 450)
        }
    }

    private fun captureOnce() {
        // The floating control is part of the captured display and can cover a
        // rating or name. Hide it for a frame before taking each screenshot.
        busy = true
        overlay?.setTemporarilyHidden(true)
        handler.postDelayed({ readFrame() }, 150)
    }

    private fun readFrame() {
        if (stopping || !active) {
            overlay?.setTemporarilyHidden(false)
            busy = false
            return
        }
        val reader = imageReader
        val image = try { reader?.acquireLatestImage() } catch (_: Throwable) { null }
        overlay?.setTemporarilyHidden(false)
        if (image == null) {
            busy = false
            return
        }
        var tmp: Bitmap? = null
        var scaled: Bitmap? = null
        try {
            tmp = imageToBitmap(image)
            image.close()

            val targetW = 1080
            val targetH = (targetW.toFloat() * tmp.height / tmp.width).toInt().coerceAtLeast(1)
            scaled = Bitmap.createScaledBitmap(tmp, targetW, targetH, true)
            if (scaled !== tmp) {
                tmp.recycle()
                tmp = null
            }
            val sbmp = scaled!!
            val sx = realW / sbmp.width.toFloat()
            val sy = realH / sbmp.height.toFloat()

            OcrAnalyzer.analyzeForGame(sbmp, requireNames = Prefs.targetName.isNotBlank()) { raw ->
                try {
                    sbmp.recycle()
                } catch (_: Throwable) {
                }
                val items = raw.map {
                    OcrItem(
                        it.text,
                        Rect(
                            (it.rect.left * sx).toInt(),
                            (it.rect.top * sy).toInt(),
                            (it.rect.right * sx).toInt(),
                            (it.rect.bottom * sy).toInt()
                        )
                    )
                }
                handler.post {
                    if (stopping) return@post
                    lastItems = items
                    val recognized = PickParser.parse(items, realW, realH)
                    android.util.Log.i("PackCapture", "Frame: ${items.size} OCR boxes, ${recognized.size} card regions, ratings=${recognized.map { it.rating }}")
                    brain.feedCoins(items, realH)
                    handleDecision(brain.decide(items, realW, realH, System.currentTimeMillis()))
                }
            }
        } catch (t: Throwable) {
            try {
                tmp?.recycle()
            } catch (_: Throwable) {
            }
            try {
                scaled?.recycle()
            } catch (_: Throwable) {
            }
            try {
                image.close()
            } catch (_: Throwable) {
            }
            android.util.Log.e("PackCapture", "Capture failed", t)
            busy = false
        }
    }

    private fun handleDecision(d: Decision) {
        if (!active || stopping) {
            busy = false
            return
        }
        if (d !is Decision.None) android.util.Log.i("PackCapture", "Decision: $d")
        when (d) {
            is Decision.Tap -> {
                val label = d.label
                val info = "→ $label · ${brain.packsDone} sobres"
                setStatus(info)
                overlay?.setStatus(info)
                updateNotification(info)

                val speed = Prefs.speed
                val minD = when (speed) {
                    2 -> 80
                    0 -> 260
                    else -> 160
                }
                val maxD = when (speed) {
                    2 -> 220
                    0 -> 620
                    else -> 380
                }
                val delay = minD + JRandom().nextInt(maxD - minD + 1)
                val ox = (JRandom().nextInt(13) - 6).toFloat()
                val oy = (JRandom().nextInt(13) - 6).toFloat()

                handler.postDelayed({
                    if (!stopping && active) {
                        // A panel dragged over a card/button must not intercept
                        // the accessibility gesture itself.
                        overlay?.setTemporarilyHidden(true)
                        // Wait for the window transaction, and keep the overlay
                        // hidden until Android reports the gesture has finished.
                        handler.postDelayed gesture@{
                            if (stopping || !active) {
                                overlay?.setTemporarilyHidden(false)
                                busy = false
                                return@gesture
                            }
                            val accepted = TapService.tap(d.x + ox, d.y + oy) { completed ->
                                handler.post {
                                    overlay?.setTemporarilyHidden(false)
                                    if (!completed && !stopping) {
                                        stopEverything("Toque cancelado; revisa accesibilidad")
                                    } else {
                                        if (completed && isSkipOrOk(label) && !stopping && active) {
                                            handler.postDelayed({ executePostActionTap() }, 150)
                                        }
                                        handler.postDelayed({ busy = false }, 320)
                                    }
                                }
                            }
                            if (!accepted) {
                                overlay?.setTemporarilyHidden(false)
                                stopEverything("No se pudo enviar el toque; revisa accesibilidad")
                            }
                        }, 150)
                    } else {
                        busy = false
                    }
                }, delay.toLong())
            }
            Decision.None -> busy = false
            is Decision.Notify -> {
                val info = d.text
                setStatus(info)
                overlay?.setStatus(info)
                busy = false
            }
            is Decision.TargetFound -> {
                active = false
                overlay?.setPaused(true)
                overlay?.setStatus("Jugador encontrado: elige tú")
                setStatus(d.text)
                updateNotification(d.text)
                showPlayerAlert(d.text)
                busy = false
            }
            is Decision.Stop -> stopEverything(d.reason)
        }
    }

    private fun isSkipOrOk(label: String): Boolean {
        val l = label.uppercase()
        return l.contains("SKIP") || l.contains("SALTAR") || l.contains("OMITIR") ||
            l == "OK" || l == "CONTINUE" || l == "CONTINUAR" || l == "ACEPTAR" ||
            l == "ACCEPT" || l == "CLAIM" || l == "RECLAMAR"
    }

    /**
     * Toque extra programado: a los ~0,3 s de un SKIP (o del OK del bonus) se
     * toca en la MISMA ZONA del SKIP para pasar de la carta final a SAVE ALL.
     * Si en pantalla hay un botón real (bonus, resultados…), se cancela y deja
     * que el motor normal lo pulse (p. ej. OK primero y luego este toque).
     */
    private fun executePostActionTap() {
        if (stopping || !active) return
        // While searching a target, never make a delayed blind tap.
        if (Prefs.targetName.isNotBlank() && Prefs.targetRating in 40..99) return
        val items = lastItems
        if (items != null && items.isNotEmpty() && brain.hasBlockingLabels(items, realW, realH)) {
            setStatus("Toque extra cancelado (botón en pantalla)")
            overlay?.setStatus("→ botón detectado")
            return
        }
        val z = brain.advanceZone(realW, realH)
        val ox = (JRandom().nextInt(9) - 4).toFloat()
        val oy = (JRandom().nextInt(9) - 4).toFloat()
        TapService.tap(z.x + ox, z.y + oy)
        val info = "→ TOQUE EXTRA · ${brain.packsDone} sobres"
        setStatus(info)
        overlay?.setStatus(info)
        updateNotification(info)
    }

    private fun stopEverything(reason: String) {
        if (stopping) return
        stopping = true
        active = false
        handler.removeCallbacksAndMessages(null)
        try {
            virtualDisplay?.release()
        } catch (_: Throwable) {
        }
        try {
            imageReader?.close()
        } catch (_: Throwable) {
        }
        try {
            projection?.stop()
        } catch (_: Throwable) {
        }
        virtualDisplay = null
        imageReader = null
        projection = null

        overlay?.hide()
        overlay = null

        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Throwable) {
        }

        statusText = "Detenido: $reason"
        try {
            Toast.makeText(applicationContext, "Bot detenido: $reason", Toast.LENGTH_LONG).show()
        } catch (_: Throwable) {
        }
        updateNotification("Detenido: $reason")

        isRunning = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun imageToBitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val buffer = plane.buffer
        buffer.rewind()
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * image.width
        val tmpBmp = Bitmap.createBitmap(
            image.width + rowPadding / pixelStride,
            image.height,
            Bitmap.Config.ARGB_8888
        )
        tmpBmp.copyPixelsFromBuffer(buffer)
        val out = Bitmap.createBitmap(tmpBmp, 0, 0, image.width, image.height)
        if (out !== tmpBmp) tmpBmp.recycle()
        return out
    }

    private fun setStatus(s: String) {
        if (statusText != s) android.util.Log.i("PackCapture", "Status: $s")
        statusText = s
    }

    // ---------------- notificación ----------------

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(NotificationManager::class.java)
            val ch = NotificationChannel(
                CHANNEL_ID,
                "PackOpener",
                NotificationManager.IMPORTANCE_LOW
            )
            mgr.createNotificationChannel(ch)
            val alert = NotificationChannel(ALERT_CHANNEL_ID, "Jugador encontrado", NotificationManager.IMPORTANCE_HIGH)
            alert.description = "Aviso cuando aparece el jugador buscado"
            mgr.createNotificationChannel(alert)
        }
    }

    private fun buildNotification(text: String): android.app.Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, CaptureService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("PackOpener Smoq27")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(0, "DETENER", stop)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun showPlayerAlert(text: String) {
        val open = PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("Jugador encontrado")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        try {
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(2, notification)
        } catch (_: SecurityException) {
            // Overlay remains paused even if notification permission was denied.
        }
    }

    private fun updateNotification(text: String) {
        try {
            val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            mgr.notify(1, buildNotification(text))
        } catch (_: Throwable) {
        }
    }

    override fun onDestroy() {
        stopping = true
        isRunning = false
        super.onDestroy()
    }
}
