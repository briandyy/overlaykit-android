package dev.overlaykit.target

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import dev.overlaykit.OverlayHostService

class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var health: TextView
    private val tick = object : Runnable {
        override fun run() {
            val value = TargetFixture.health()
            if (value > 0 && !HealthAdapter.godEnabled()) TargetFixture.setHealth(value - 1)
            render()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TargetProfile.load(this)
        health = TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = 64f
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(health, LinearLayout.LayoutParams(-1, -2))
            addView(Button(context).apply {
                text = "Open health panel"
                setOnClickListener {
                    if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this@MainActivity)) {
                        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                    } else {
                        val error = OverlayHostService.start(this@MainActivity, TargetOverlay::class.java)
                        if (error != null) android.widget.Toast.makeText(context, error, android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            })
        })
    }

    override fun onStart() {
        super.onStart()
        render()
        handler.postDelayed(tick, 1000)
    }

    override fun onStop() {
        handler.removeCallbacks(tick)
        super.onStop()
    }

    private fun render() {
        val value = TargetFixture.health()
        health.text = if (value < 0) "Unavailable" else value.toString()
    }
}
