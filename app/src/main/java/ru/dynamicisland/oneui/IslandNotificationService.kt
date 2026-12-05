package ru.dynamicisland.oneui

import android.content.Context
import android.app.Notification
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class IslandNotificationService : NotificationListenerService() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var islandView: LinearLayout? = null
    private val activeNotifications = LinkedHashMap<String, StatusBarNotification>()

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        // Restore notifications that were already active when Android connected the listener.
        activeNotifications.clear()
        getActiveNotifications()?.forEach { sbn ->
            if (sbn.packageName != packageName &&
                !isCallNotification(sbn) &&
                getSharedPreferences("island_settings", Context.MODE_PRIVATE)
                    .getBoolean(sbn.packageName, true)
            ) {
                activeNotifications[sbn.packageName] = sbn
            }
        }
        while (activeNotifications.size > 2) {
            activeNotifications.remove(activeNotifications.keys.first())
        }
        mainHandler.post { renderIsland() }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName || isCallNotification(sbn)) {
            synchronized(activeNotifications) { activeNotifications.remove(sbn.packageName) }
            mainHandler.post { renderIsland() }
            return
        }
        val enabled = getSharedPreferences("island_settings", Context.MODE_PRIVATE)
            .getBoolean(sbn.packageName, true)
        if (!enabled) return
        synchronized(activeNotifications) {
            activeNotifications[sbn.packageName] = sbn
            while (activeNotifications.size > 2) {
                activeNotifications.remove(activeNotifications.keys.first())
            }
        }
        mainHandler.post { renderIsland() }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        synchronized(activeNotifications) {
            // Ignore removal callbacks for an older notification replaced by a newer one.
            if (activeNotifications[sbn.packageName]?.key == sbn.key) {
                activeNotifications.remove(sbn.packageName)
            }
        }
        mainHandler.post { renderIsland() }
    }

    private fun renderIsland() {
        val wm = windowManager ?: return
        if (!Settings.canDrawOverlays(this)) return
        removeIsland()

        val settings = getSharedPreferences("island_settings", Context.MODE_PRIVATE)
        val showSecond = settings.getBoolean("show_second", true)
        val events = synchronized(activeNotifications) {
            activeNotifications.values
                .filter { notification ->
                    !isCallNotification(notification) &&
                    getSharedPreferences("island_settings", Context.MODE_PRIVATE)
                        .getBoolean(notification.packageName, true)
                }
                .toList()
                .takeLast(if (showSecond) 2 else 1)
        }
        if (events.isEmpty()) return

        val islandColor = when (settings.getString("island_color", "black")) {
            "graphite" -> Color.rgb(48, 48, 52)
            "purple" -> Color.rgb(76, 45, 112)
            "blue" -> Color.rgb(25, 65, 120)
            else -> Color.BLACK
        }
        val scale = 0.85f + settings.getInt("island_size", 12).coerceIn(0, 30) / 100f
        val topOffset = settings.getInt("island_offset", 3).coerceIn(0, 30)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val first = events[0]
        val extras = first.notification.extras
        val title = extras.getCharSequence("android.title")?.toString()
            ?.takeIf { it.isNotBlank() } ?: getAppLabel(first.packageName)
        val message = extras.getCharSequence("android.text")?.toString().orEmpty()

        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((dp(20) * scale).toInt(), (dp(9) * scale).toInt(), (dp(20) * scale).toInt(), (dp(9) * scale).toInt())
            background = GradientDrawable().apply {
                setColor(islandColor)
                cornerRadius = dp(30) * scale
                setStroke(dp(1), Color.rgb(48, 48, 48))
            }
            elevation = dp(10).toFloat()
        }
        pill.addView(TextView(this).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 13f * scale
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
        })
        if (message.isNotBlank()) {
            pill.addView(TextView(this).apply {
                text = message
                setTextColor(Color.LTGRAY)
                textSize = 11f * scale
                maxLines = 1
            })
        }
        container.addView(pill)

        if (events.size > 1) {
            val second = events[1]
            val circle = ImageView(this).apply {
                setImageDrawable(packageManager.getApplicationIcon(second.packageName))
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setPadding((dp(9) * scale).toInt(), (dp(9) * scale).toInt(), (dp(9) * scale).toInt(), (dp(9) * scale).toInt())
                background = GradientDrawable().apply {
                    setColor(islandColor)
                    shape = GradientDrawable.OVAL
                    setStroke(dp(1), Color.rgb(48, 48, 48))
                }
                elevation = dp(10).toFloat()
                contentDescription = getAppLabel(second.packageName)
            }
            container.addView(circle, LinearLayout.LayoutParams((dp(42) * scale).toInt(), (dp(42) * scale).toInt()).apply {
                marginStart = dp(5)
            })
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            // Top-center placement keeps the island on the camera/status-bar line.
            y = dp(topOffset)
        }

        islandView = container
        try {
            wm.addView(container, params)
        } catch (_: Exception) {
            islandView = null
        }
    }

    private fun isCallNotification(sbn: StatusBarNotification): Boolean {
        val notification = sbn.notification
        val template = notification.extras?.getString(Notification.EXTRA_TEMPLATE).orEmpty()
        return notification.category == Notification.CATEGORY_CALL ||
            template.contains("CallStyle", ignoreCase = true)
    }

    private fun getAppLabel(packageId: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageId, 0)).toString()
    } catch (_: Exception) {
        "Уведомление"
    }

    private fun removeIsland() {
        islandView?.let {
            try { windowManager?.removeView(it) } catch (_: Exception) { }
        }
        islandView = null
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        removeIsland()
        activeNotifications.clear()
        super.onDestroy()
    }
}
