package com.nexapp.ettube

import android.app.Activity
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView

/**
 * A black screen on the phone while the video is on the car screen.
 *
 * Android stops apps when the phone goes to sleep, and the picture on the car screen goes with
 * them. Instead of letting the phone sleep, this screen keeps it awake at the lowest brightness,
 * all black: on the phone it looks switched off, and the car keeps playing.
 *
 * A long press closes it and gives the phone back (a long press, so a pocket cannot do it).
 */
class DimActivity : Activity() {

    companion object {
        @Volatile
        var current: DimActivity? = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = this
        Journal.add("dim onCreate")

        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val attrs = window.attributes
        attrs.screenBrightness = 0.01f
        window.attributes = attrs

        val text = TextView(this)
        text.setBackgroundColor(Color.BLACK)
        text.setTextColor(Color.rgb(70, 70, 70))
        text.textSize = 15f
        text.gravity = Gravity.CENTER
        text.setLineSpacing(0f, 1.4f)
        text.text = "E.T Tube פועל על מסך האוטו\nלחיצה ארוכה על המסך מחזירה את הטלפון"
        text.setOnLongClickListener {
            close()
            true
        }
        setContentView(text)
        // No immersive mode on purpose: hiding the system bars makes Android put its own
        // "viewing full screen" panel on top, and that panel swallows the long press.
    }

    /** During a call the phone gets its normal light back, so the caller and the buttons can be seen. */
    fun lightUp(on: Boolean) {
        val attrs = window.attributes
        attrs.screenBrightness =
            if (on) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE else 0.01f
        window.attributes = attrs
    }

    private fun close() {
        Journal.add("dim closed by touch")
        MainActivity.dimDismissed = true
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        close()
    }

    override fun onStop() {
        Journal.add("dim onStop")
        super.onStop()
    }

    override fun onDestroy() {
        if (current === this) current = null
        Journal.add("dim onDestroy")
        super.onDestroy()
    }
}
