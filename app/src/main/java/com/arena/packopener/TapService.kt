package com.arena.packopener

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent

/**
 * Servicio de accesibilidad cuyo único trabajo es tocar la pantalla
 * (dispatchGesture) cuando el bot se lo pide. No lee contenido de ventanas.
 */
class TapService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: TapService? = null
            private set

        fun isRunning(): Boolean = instance != null

        /** Toca la pantalla en (x, y) en coordenadas reales de pantalla. */
        fun tap(x: Float, y: Float, finished: ((Boolean) -> Unit)? = null): Boolean {
            val svc = instance ?: return false
            return try {
                val path = Path().apply { moveTo(x, y) }
                val stroke = GestureDescription.StrokeDescription(path, 0, 60)
                val gesture = GestureDescription.Builder().addStroke(stroke).build()
                svc.dispatchGesture(gesture, object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        android.util.Log.i("PackGesture", "Gesture completed")
                        finished?.invoke(true)
                    }
                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        android.util.Log.w("PackGesture", "Gesture cancelled")
                        finished?.invoke(false)
                    }
                }, null)
            } catch (t: Throwable) {
                false
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        android.util.Log.i("PackGesture", "Accessibility connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // no necesitamos eventos
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }
}
