package com.echo.assistant.service

import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.echo.assistant.MainActivity

/**
 * Cross-device "Wave" floating liquid-glass pill overlay.
 * Works on any Android phone (not tied to a specific brand).
 * Provides one-tap Ask Echo, live Transcribe (dictate to Notes), and Song ID.
 */
class FloatingOrbService : Service() {

    private var windowManager: WindowManager? = null
    private var pillView: View? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        val wm = getSystemService(WINDOW_SERVICE) as? WindowManager ?: run {
            stopSelf()
            return
        }
        windowManager = wm
        val dp = resources.displayMetrics.density

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((12 * dp).toInt(), (8 * dp).toInt(), (12 * dp).toInt(), (8 * dp).toInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 28 * dp
                setColor(Color.argb(208, 15, 23, 42))
                setStroke((1 * dp).toInt(), Color.argb(95, 255, 255, 255))
            }
        }

        val label = TextView(this).apply {
            text = "Wave"
            setTextColor(Color.argb(220, 255, 255, 255))
            textSize = 12f
            setPadding((4 * dp).toInt(), 0, (4 * dp).toInt(), 0)
        }

        val askBtn = buildActionChip("Ask", dp) {
            launchMain(MainActivity.ACTION_START_LISTENING)
        }
        val transcribeBtn = buildActionChip("Transcribe", dp) {
            launchMain(MainActivity.ACTION_OPEN_WAVE_DICTATE)
        }
        val songBtn = buildActionChip("Song ID", dp) {
            launchMain(MainActivity.ACTION_IDENTIFY_SONG)
        }

        container.addView(label)
        container.addView(spacer(dp, 6))
        container.addView(askBtn)
        container.addView(spacer(dp, 6))
        container.addView(transcribeBtn)
        container.addView(spacer(dp, 6))
        container.addView(songBtn)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = (32 * dp).toInt()
        }

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        container.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - initialTouchX).toInt()
                    params.y = initialY - (event.rawY - initialTouchY).toInt()
                    runCatching { windowManager?.updateViewLayout(container, params) }
                    true
                }
                else -> false
            }
        }

        val added = runCatching {
            wm.addView(container, params)
            true
        }.getOrDefault(false)

        if (added) {
            pillView = container
        } else {
            stopSelf()
        }
    }

    private fun launchMain(actionName: String) {
        val launch = Intent(this, MainActivity::class.java).apply {
            action = actionName
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        runCatching { startActivity(launch) }
    }

    private fun spacer(dp: Float, widthDp: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams((widthDp * dp).toInt(), 1)
    }

    private fun buildActionChip(label: String, dp: Float, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 11.5f
            setPadding((9 * dp).toInt(), (6 * dp).toInt(), (9 * dp).toInt(), (6 * dp).toInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 18 * dp
                setColor(Color.argb(55, 255, 255, 255))
            }
            setOnClickListener { onClick() }
        }
    }

    override fun onDestroy() {
        pillView?.let { runCatching { windowManager?.removeView(it) } }
        pillView = null
        super.onDestroy()
    }
}

