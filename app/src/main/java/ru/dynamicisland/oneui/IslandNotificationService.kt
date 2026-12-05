package ru.dynamicisland.oneui

import android.app.Notification
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Build
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class IslandNotificationService : NotificationListenerService() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var islandView: LinearLayout? = null
    private val activeNotifications = LinkedHashMap<String, StatusBarNotification>()
    private val settingsReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            mainHandler.post { renderIsland() }
        }
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val filter = IntentFilter("ru.dynamicisland.oneui.SETTINGS_CHANGED")
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(settingsReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else {
            @Suppress("DEPRECATION")
            registerReceiver(settingsReceiver, filter)
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        activeNotifications.clear()
        getActiveNotifications()?.forEach { sbn ->
            if (sbn.packageName != packageName && !isCallNotification(sbn) &&
                getSharedPreferences("island_settings", Context.MODE_PRIVATE).getBoolean(sbn.packageName, true)) {
                activeNotifications[sbn.packageName] = sbn
            }
        }
        trimNotifications()
        mainHandler.post { renderIsland() }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName || isCallNotification(sbn)) {
            synchronized(activeNotifications) { activeNotifications.remove(sbn.packageName) }
            mainHandler.post { renderIsland() }
            return
        }
        val prefs = getSharedPreferences("island_settings", Context.MODE_PRIVATE)
        if (!prefs.getBoolean(sbn.packageName, true)) return
        synchronized(activeNotifications) { activeNotifications[sbn.packageName] = sbn }
        trimNotifications()
        mainHandler.post { renderIsland() }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        synchronized(activeNotifications) {
            if (activeNotifications[sbn.packageName]?.key == sbn.key) activeNotifications.remove(sbn.packageName)
        }
        mainHandler.post { renderIsland() }
    }

    private fun trimNotifications() {
        val max = getSharedPreferences("island_settings", Context.MODE_PRIVATE).getInt("max_apps", 2).coerceIn(1, 3)
        synchronized(activeNotifications) {
            while (activeNotifications.size > max) activeNotifications.remove(activeNotifications.keys.first())
        }
    }

    private fun renderIsland() {
        val wm = windowManager ?: return
        if (!Settings.canDrawOverlays(this)) return
        val settings = getSharedPreferences("island_settings", Context.MODE_PRIVATE)
        val mode = settings.getString("show_mode", "notifications") ?: "notifications"
        val maxApps = settings.getInt("max_apps", 2).coerceIn(1, 3)
        val events = synchronized(activeNotifications) {
            activeNotifications.values.filter { sbn ->
                !isCallNotification(sbn) &&
                    settings.getBoolean(sbn.packageName, true) &&
                    (mode != "media" || isMediaNotification(sbn))
            }.takeLast(maxApps)
        }
        if (mode != "always" && events.isEmpty()) {
            removeIsland()
            return
        }

        val opacity = settings.getInt("island_opacity", 100).coerceIn(20, 100)
        val alpha = (255 * opacity / 100f).toInt()
        val baseColor = when (settings.getString("island_color", "black")) {
            "graphite" -> Color.rgb(48, 48, 52)
            "purple" -> Color.rgb(76, 45, 112)
            "blue" -> Color.rgb(25, 65, 120)
            else -> Color.BLACK
        }
        val islandColor = Color.argb(alpha, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))
        val scale = 0.85f + settings.getInt("island_size", 12).coerceIn(0, 30) / 100f
        val topOffset = settings.getInt("island_offset", 3).coerceIn(0, 60)
        val glow = settings.getInt("island_glow", 5).coerceIn(0, 20)
        val shape = settings.getString("island_shape", "pill") ?: "pill"

        // Remove the previous overlay before creating a replacement.
        // Otherwise every notification/settings update can leak another window.
        islandView?.let { previous ->
            try {
                previous.animate().cancel()
                wm.removeView(previous)
            } catch (_: Exception) { }
        }
        islandView = null

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            this.alpha = if (settings.getBoolean("animations", true)) 0f else 1f
            scaleX = if (settings.getBoolean("animations", true)) 0.82f else 1f
            scaleY = if (settings.getBoolean("animations", true)) 0.82f else 1f
        }
        val first = events.firstOrNull()
        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            val horizontalPad = if (shape == "compact") 14 else if (shape == "wide") 25 else 19
            val verticalPad = if (shape == "compact") 6 else 9
            setPadding((dp(horizontalPad) * scale).toInt(), (dp(verticalPad) * scale).toInt(),
                (dp(horizontalPad) * scale).toInt(), (dp(verticalPad) * scale).toInt())
            background = GradientDrawable().apply {
                setColor(islandColor)
                cornerRadius = if (shape == "compact") dp(18) * scale else dp(32) * scale
                if (glow > 0) setStroke(dp(1 + glow / 10), Color.argb((alpha * glow / 35).coerceAtMost(180), 110, 160, 255))
            }
            elevation = dp(3 + glow).toFloat()
        }
        val titleText = if (first == null) "Dynamic Island" else {
            first.notification.extras.getCharSequence("android.title")?.toString()
                ?.takeIf { it.isNotBlank() } ?: getAppLabel(first.packageName)
        }
        pill.addView(TextView(this).apply {
            text = titleText
            setTextColor(Color.WHITE)
            textSize = 13f * scale
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
        })
        val message = first?.notification?.extras?.getCharSequence("android.text")?.toString().orEmpty()
        if (message.isNotBlank()) pill.addView(TextView(this).apply {
            text = message
            setTextColor(Color.LTGRAY)
            textSize = 11f * scale
            maxLines = 1
        })
        container.addView(pill)
        if (events.size > 1) {
            events.drop(1).forEach { second ->
                val circle = ImageView(this).apply {
                    setImageDrawable(packageManager.getApplicationIcon(second.packageName))
                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                    setPadding(dp(9), dp(9), dp(9), dp(9))
                    background = GradientDrawable().apply {
                        setColor(islandColor)
                        this.shape = GradientDrawable.OVAL
                        if (glow > 0) setStroke(dp(1), Color.argb((alpha * glow / 35).coerceAtMost(180), 110, 160, 255))
                    }
                    elevation = dp(3 + glow).toFloat()
                    contentDescription = getAppLabel(second.packageName)
                }
                container.addView(circle, LinearLayout.LayoutParams((dp(42) * scale).toInt(), (dp(42) * scale).toInt()).apply {
                    marginStart = dp(6)
                })
            }
        }

        val alignment = settings.getString("island_alignment", "center")
        val horizontalGravity = when (alignment) {
            "left" -> Gravity.LEFT
            "right" -> Gravity.RIGHT
            else -> Gravity.CENTER_HORIZONTAL
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or horizontalGravity
            y = dp(topOffset)
            if (alignment == "left") x = dp(10)
            if (alignment == "right") x = dp(10)
        }

        islandView = container
        try {
            wm.addView(container, params)
            if (settings.getBoolean("animations", true)) {
                container.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(260).setInterpolator(DecelerateInterpolator()).start()
            }
        } catch (_: Exception) {
            islandView = null
        }
    }

    private fun isMediaNotification(sbn: StatusBarNotification): Boolean {
        val notification = sbn.notification
        val template = notification.extras?.getString(Notification.EXTRA_TEMPLATE).orEmpty()
        return notification.category == Notification.CATEGORY_TRANSPORT ||
            template.contains("MediaStyle", ignoreCase = true) ||
            notification.extras?.containsKey("android.mediaSession") == true
    }

    private fun isCallNotification(sbn: StatusBarNotification): Boolean {
        val notification = sbn.notification
        val template = notification.extras?.getString(Notification.EXTRA_TEMPLATE).orEmpty()
        return notification.category == Notification.CATEGORY_CALL ||
            template.contains("CallStyle", ignoreCase = true)
    }

    private fun getAppLabel(packageId: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageId, 0)).toString()
    } catch (_: Exception) { "Уведомление" }

    private fun removeIsland() {
        islandView?.let { view ->
            try {
                if (view.isAttachedToWindow) {
                    view.animate().cancel()
                    view.animate().alpha(0f).scaleX(0.9f).scaleY(0.9f).setDuration(100)
                        .withEndAction { try { windowManager?.removeView(view) } catch (_: Exception) { } }
                        .start()
                } else windowManager?.removeView(view)
            } catch (_: Exception) { }
        }
        islandView = null
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        try { unregisterReceiver(settingsReceiver) } catch (_: Exception) { }
        removeIsland()
        activeNotifications.clear()
        super.onDestroy()
    }
}
