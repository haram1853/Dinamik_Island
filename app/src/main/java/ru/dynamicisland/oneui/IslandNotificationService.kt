package ru.dynamicisland.oneui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class IslandNotificationService : NotificationListenerService() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var islandView: LinearLayout? = null
    private var hideTask: Runnable? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName || sbn.isOngoing) return

        val show = getSharedPreferences("island_settings", Context.MODE_PRIVATE)
            .getBoolean(sbn.packageName, true)
        if (!show) return

        val extras = sbn.notification.extras
        val title = extras.getCharSequence("android.title")?.toString()
            ?.takeIf { it.isNotBlank() } ?: getAppLabel(sbn.packageName)
        val message = extras.getCharSequence("android.text")?.toString().orEmpty()

        mainHandler.post { showIsland(title, message) }
    }

    private fun getAppLabel(packageId: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageId, 0)).toString()
    } catch (_: Exception) {
        "Уведомление"
    }

    private fun showIsland(title: String, message: String) {
        val wm = windowManager ?: return
        if (!Settings.canDrawOverlays(this)) return
        removeIsland()

        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(22), dp(12), dp(22), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.BLACK)
                cornerRadius = dp(32).toFloat()
                setStroke(dp(1), Color.rgb(55, 55, 55))
            }
            elevation = dp(12).toFloat()
        }

        pill.addView(TextView(this).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
        })
        if (message.isNotBlank()) {
            pill.addView(TextView(this).apply {
                text = message
                setTextColor(Color.LTGRAY)
                textSize = 12f
                maxLines = 2
            })
        }

        val params = WindowManager.LayoutParams(
            dp(300),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(8)
        }

        islandView = pill
        try {
            wm.addView(pill, params)
        } catch (_: Exception) {
            islandView = null
            return
        }

        hideTask = Runnable { removeIsland() }
        mainHandler.postDelayed(hideTask!!, 4500)
    }

    private fun removeIsland() {
        hideTask?.let { mainHandler.removeCallbacks(it) }
        hideTask = null
        islandView?.let {
            try { windowManager?.removeView(it) } catch (_: Exception) { }
        }
        islandView = null
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        removeIsland()
        super.onDestroy()
    }
}
