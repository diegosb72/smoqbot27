package com.arena.packopener

import android.app.Activity
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView

/** A screen-driven test double. Real MediaProjection and gestures operate on it. */
class FakeGameActivity : Activity() {
    private lateinit var image: ImageView
    private val files = listOf("pick_bremer.jpg", "pick_next.jpg", "pack_skip.jpg", "pack_actions.jpg", "pack_next.jpg")
    private var step = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        android.util.Log.i("FakeGame", "created")
        @Suppress("DEPRECATION")
        window.setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN
        image = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_XY }
        setContentView(image)
        getSharedPreferences("game_test", MODE_PRIVATE).edit().clear().putInt("step", 0).commit()
        showStep()
    }

    private fun showStep() {
        if (step < files.size) assets.open(files[step]).use { image.setImageBitmap(BitmapFactory.decodeStream(it)) }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action != MotionEvent.ACTION_UP) return true
        val x = event.x / image.width
        val y = event.y / image.height
        val correct = when (step) {
            0 -> x in .12f.. .42f && y in .17f.. .36f // Bremer 86
            1 -> x in .64f.. .92f && y in .73f.. .83f // Next pack
            2 -> x in .35f.. .65f && y in .70f.. .80f // Skip
            3 -> x in .60f.. .90f && y in .70f.. .80f // Save all
            4 -> x in .48f.. .80f && y in .70f.. .80f // Next pack
            else -> false
        }
        val prefs = getSharedPreferences("game_test", MODE_PRIVATE)
        if (correct) {
            step++
            android.util.Log.i("FakeGame", "step=$step x=$x y=$y")
            prefs.edit().putInt("step", step).putString("last", "$x,$y").commit()
            showStep()
        } else {
            android.util.Log.w("FakeGame", "bad step=$step x=$x y=$y")
            prefs.edit().putString("bad", "step=$step x=$x y=$y").commit()
        }
        return true
    }
}
