package com.dbselr.ec.call

import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/** Full-screen incoming-call screen shown over the lock screen by the CallStyle notification. */
class IncomingCallActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        val name = intent.getStringExtra(CallService.EXTRA_CALLER_NAME) ?: "Colleague"
        val pad = (24 * resources.displayMetrics.density).toInt()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(pad, pad, pad, pad)
        }
        layout.addView(TextView(this).apply {
            text = name
            textSize = 28f
            gravity = Gravity.CENTER
        })
        layout.addView(TextView(this).apply {
            text = "Enterprise Connect call"
            gravity = Gravity.CENTER
            setPadding(0, pad / 2, 0, pad * 2)
        })
        layout.addView(Button(this).apply {
            text = "Answer"
            setOnClickListener { send(CallService.ACTION_ANSWER) }
        })
        layout.addView(Button(this).apply {
            text = "Decline"
            setOnClickListener { send(CallService.ACTION_DECLINE) }
        })
        setContentView(layout)
    }

    private fun send(action: String) {
        startService(callServiceIntent(action))
        finish()
    }
}
