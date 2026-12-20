package com.echo.assistant.service

import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.media.AudioManager
import com.echo.assistant.MainActivity

/**
 * Cross-device "Now Bar" floating liquid-glass pill overlay.
 * Works on any Android phone (not restricted to a specific OEM).
 * Provides one-tap Ask Echo, Media Play/Pause, and Torch controls.
 */
class FloatingOrbService : Service() {

    private var windowManager: WindowManager? = null
    private var pillView: View? = null
    private var torchOn = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val dp = resources.displayMetrics.density

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((14 * dp).toInt(), (8 * dp).toInt(), (14 * dp).toInt(), (8 * dp).toInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 28 * dp
                setColor(Color.argb(196, 15, 23, 42))
                setStroke((1 * dp).toInt(), Color.argb(95, 255, 255, 255))
            }
        }

        val micBtn = buildActionChip("Ask", dp) {
            val launch = Intent(this, MainActivity::class.java).apply {
                action = MainActivity.ACTION_START_LISTENING
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            startActivity(launch)
        }
        val mediaBtn = buildActionChip("Play/Pause", dp) {
            val am = getSystemService(AUDIO_SERVICE) as AudioManager
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        }
        val torchBtn = buildActionChip("Torch", dp) {
            runCatching {
                val cm = getSystemService(CAMERA_SERVICE) as CameraManager
                val camId = cm.cameraIdList.firstOrNull { id ->
                    cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                } ?: return@runCatching
                torchOn = !torchOn
                cm.setTorchMode(camId, torchOn)
            }
        }

        container.addView(micBtn)
        container.addView(spacer(dp))
        container.addView(mediaBtn)
        container.addView(spacer(dp))
        container.addView(torchBtn)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = (28 * dp).toInt()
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
                    windowManager?.updateViewLayout(container, params)
                    true
                }
                else -> false
            }
        }

        pillView = container
        windowManager?.addView(container, params)
    }

    private fun spacer(dp: Float): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams((10 * dp).toInt(), 1)
    }

    private fun buildActionChip(label: String, dp: Float, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 12f
            setPadding((10 * dp).toInt(), (6 * dp).toInt(), (10 * dp).toInt(), (6 * dp).toInt())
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
