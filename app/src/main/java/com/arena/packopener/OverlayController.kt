package com.arena.packopener

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.AlphaAnimation
import android.view.animation.Animation
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Panel flotante premium: borde luminoso, LED de estado
 * (verde = activo, ámbar = pausado) y arrastrable.
 * Mantiene la pantalla encendida mientras está visible.
 */
class OverlayController(private val ctx: Context, private val cb: Callbacks) {

    interface Callbacks {
        fun onTogglePause()
        fun onClose()
    }

    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var root: LinearLayout? = null
    private var status: TextView? = null
    private var btnPause: TextView? = null
    private var led: View? = null
    private var params: WindowManager.LayoutParams? = null

    private val pulse = AlphaAnimation(1f, 0.35f).apply {
        duration = 800
        repeatMode = Animation.REVERSE
        repeatCount = Animation.INFINITE
    }

    fun show() {
        if (root != null) return
        val density = ctx.resources.displayMetrics.density
        val pad = (14 * density).toInt()
        val padS = (8 * density).toInt()

        val lay = LinearLayout(ctx)
        lay.orientation = LinearLayout.VERTICAL
        lay.setBackgroundResource(R.drawable.bg_overlay)
        lay.setPadding(pad, padS, pad, padS)

        // fila superior: asa de arrastre
        val handle = TextView(ctx).apply {
            text = "••••"
            textSize = 11f
            setTextColor(0x55FFFFFF)
            gravity = Gravity.CENTER
            setPadding(0, padS / 2, 0, padS / 2)
        }

        // fila principal: LED + estado + controles
        val row = LinearLayout(ctx)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL

        led = View(ctx).apply {
            val s = (9 * density).toInt()
            layoutParams = LinearLayout.LayoutParams(s, s)
            setBackgroundResource(R.drawable.dot_green)
            startAnimation(pulse)
        }

        status = TextView(ctx).apply {
            text = "PackOpener"
            textSize = 12f
            setTextColor(0xFFE9EFF3.toInt())
            setPadding((10 * density).toInt(), 0, 0, 0)
            gravity = Gravity.CENTER_VERTICAL
        }

        btnPause = TextView(ctx).apply {
            text = "⏸"
            textSize = 16f
            setTextColor(0xFF2DD4BF.toInt())
            setPadding(padS * 2, padS, padS * 2, padS)
            setOnClickListener { cb.onTogglePause() }
        }

        val btnClose = TextView(ctx).apply {
            text = "✕"
            textSize = 15f
            setTextColor(0xFFF87171.toInt())
            setPadding(padS * 2, padS, padS, padS)
            setOnClickListener { cb.onClose() }
        }

        row.addView(led)
        row.addView(status, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(btnPause)
        row.addView(btnClose)

        lay.addView(handle)
        lay.addView(row)

        @Suppress("DEPRECATION")
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            WindowManager.LayoutParams.TYPE_PHONE

        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (24 * density).toInt()
            // Keep the default panel above the cards. It can still be dragged.
            y = 0
        }
        params = p

        makeDraggable(lay, handle)
        wm.addView(lay, p)
        root = lay
    }

    /** Temporarily get out of the way of capture and accessibility taps. */
    fun setTemporarilyHidden(hidden: Boolean) {
        val view = root ?: return
        val p = params ?: return
        view.visibility = if (hidden) View.INVISIBLE else View.VISIBLE
        p.flags = if (hidden) p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            else p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        try { wm.updateViewLayout(view, p) } catch (_: IllegalArgumentException) { }
    }

    fun setStatus(text: String) {
        // El panel está ENCIMA del juego y la OCR puede leerlo: se sustituyen las
        // palabras clave por sinónimos para que nunca se confundan con botones.
        var t = text
        val map = listOf(
            "SELL DUPLICATES" to "vender dup", "GO TO CARDS" to "—",
            "NEXT PACK" to "sig. sobre", "SAVE ALL" to "guardar todo",
            "SELL ALL" to "vender todo", "MY CARDS" to "mis cartas",
            "COMPRAR" to "compra", "ABRIR" to "apertura",
            "CONFIRM" to "vale", "AVANZAR" to "avance",
            "PICK" to "elegida", "SKIP" to "salto", "BONUS" to "aviso",
            "SELL" to "vender", "OPEN" to "abrir", "BUY" to "comprar",
            "STOP" to "alto", "SEARCH" to "busqueda", "BUSCAR" to "busqueda",
            "SUBIR" to "subida", "QUITAR" to "quita", "OK" to "vale"
        )
        for ((k, v) in map) {
            t = t.replace(Regex("""\b$k\b""", RegexOption.IGNORE_CASE), v)
        }
        status?.text = t.take(60)
    }

    fun setPaused(paused: Boolean) {
        btnPause?.text = if (paused) "▶" else "⏸"
        led?.let {
            it.clearAnimation()
            it.setBackgroundResource(if (paused) R.drawable.dot_amber else R.drawable.dot_green)
            if (!paused) it.startAnimation(pulse)
        }
    }

    fun hide() {
        val v = root ?: return
        try {
            wm.removeView(v)
        } catch (_: Throwable) {
        }
        root = null
    }

    private fun makeDraggable(view: View, handle: View) {
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        handle.setOnTouchListener { _, event ->
            val p = params ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = p.x
                    startY = p.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    p.x = startX + (event.rawX - touchX).toInt()
                    p.y = startY + (event.rawY - touchY).toInt()
                    try {
                        wm.updateViewLayout(view, p)
                    } catch (_: Throwable) {
                    }
                    true
                }
                else -> false
            }
        }
    }
}
