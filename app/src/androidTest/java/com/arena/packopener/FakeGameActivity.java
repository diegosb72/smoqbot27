package com.arena.packopener;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import java.io.IOException;
import java.io.InputStream;

/** Real capture and accessibility gestures operate on this test-only screen. */
public class FakeGameActivity extends Activity {
    private ImageView image;
    private final String[] files = {"pick_bremer.jpg", "pick_next.jpg", "pack_skip.jpg", "pack_actions.jpg", "pack_next.jpg"};
    private int step = 0;

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Log.i("FakeGame", "created");
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN);
        image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.FIT_XY);
        setContentView(image);
        getSharedPreferences("game_test", MODE_PRIVATE).edit().clear().putInt("step", 0).commit();
        showStep();
    }
    private void showStep() {
        if (step >= files.length) return;
        try (InputStream stream = getAssets().open(files[step])) {
            image.setImageBitmap(BitmapFactory.decodeStream(stream));
        } catch (IOException e) { throw new RuntimeException(e); }
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        Log.i("FakeGame", "event=" + event.getAction() + " x=" + event.getX() + " y=" + event.getY());
        return super.dispatchTouchEvent(event);
    }
    @Override public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() != MotionEvent.ACTION_UP) return true;
        float x = event.getX() / image.getWidth(), y = event.getY() / image.getHeight();
        boolean correct;
        switch (step) {
            case 0: correct = x >= .12f && x <= .42f && y >= .17f && y <= .36f; break;
            case 1: correct = x >= .64f && x <= .92f && y >= .73f && y <= .83f; break;
            case 2: correct = x >= .35f && x <= .65f && y >= .70f && y <= .80f; break;
            case 3: correct = x >= .60f && x <= .90f && y >= .70f && y <= .80f; break;
            case 4: correct = x >= .48f && x <= .80f && y >= .70f && y <= .80f; break;
            default: correct = false;
        }
        SharedPreferences prefs = getSharedPreferences("game_test", MODE_PRIVATE);
        if (correct) {
            step++;
            Log.i("FakeGame", "step=" + step + " x=" + x + " y=" + y);
            prefs.edit().putInt("step", step).putString("last", x + "," + y).commit();
            showStep();
        } else {
            Log.w("FakeGame", "bad step=" + step + " x=" + x + " y=" + y);
            prefs.edit().putString("bad", "step=" + step + " x=" + x + " y=" + y).commit();
        }
        return true;
    }
}
