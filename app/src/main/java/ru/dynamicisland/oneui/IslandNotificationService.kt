package ru.dynamicisland.oneui

import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

class IslandNotificationService : NotificationListenerService() {
    private val handler = Handler(Looper.getMainLooper())
    private var wm: WindowManager? = null
    private var island: LinearLayout? = null
    private var expanded = false
    private val notifications = LinkedHashMap<String, StatusBarNotification>()
    private val prefs get() = getSharedPreferences("island_settings", Context.MODE_PRIVATE)

    private val settingsReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) { handler.post { render() } }
    }

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val filter = IntentFilter("ru.dynamicisland.oneui.SETTINGS_CHANGED")
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(settingsReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else {
            @Suppress("DEPRECATION")
            registerReceiver(settingsReceiver, filter)
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        synchronized(notifications) {
            notifications.clear()
            getActiveNotifications()?.forEach { sbn ->
                if (isAllowed(sbn)) notifications[sbn.packageName] = sbn
            }
            trimLocked()
        }
        handler.post { render() }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName || (!prefs.getBoolean("show_calls", false) && isCall(sbn))) {
            synchronized(notifications) { notifications.remove(sbn.packageName) }
            handler.post { render() }
            return
        }
        if (!isAllowed(sbn)) return
        synchronized(notifications) {
            notifications[sbn.packageName] = sbn
            trimLocked()
        }
        handler.post { render() }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        synchronized(notifications) {
            if (notifications[sbn.packageName]?.key == sbn.key) notifications.remove(sbn.packageName)
        }
        handler.post { render() }
    }

    private fun isAllowed(sbn: StatusBarNotification): Boolean =
        sbn.packageName != packageName &&
            (prefs.getBoolean("show_calls", false) || !isCall(sbn)) &&
            prefs.getBoolean(sbn.packageName, true)

    private fun isCall(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification
        val template = n.extras?.getString(Notification.EXTRA_TEMPLATE).orEmpty()
        return n.category == Notification.CATEGORY_CALL || template.contains("CallStyle", true)
    }

    private fun isMedia(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification
        val template = n.extras?.getString(Notification.EXTRA_TEMPLATE).orEmpty()
        return n.category == Notification.CATEGORY_TRANSPORT ||
            template.contains("MediaStyle", true) ||
            n.extras?.containsKey("android.mediaSession") == true
    }

    private fun trimLocked() {
        val max = prefs.getInt("max_apps", 2).coerceIn(1, 3)
        while (notifications.size > max) notifications.remove(notifications.keys.first())
    }

    private fun render() {
        val manager = wm ?: return
        if (!Settings.canDrawOverlays(this)) { removeNow(); return }
        val mode = prefs.getString("display_mode", "events") ?: "events"
        val max = prefs.getInt("max_apps", 2).coerceIn(1, 3)
        val active = synchronized(notifications) {
            notifications.values.filter { isAllowed(it) && (mode != "media" || isMedia(it)) }.takeLast(max)
        }
        if (active.isEmpty() && mode != "always") { hide(); return }

        val opacity = prefs.getInt("island_opacity", 100).coerceIn(30, 100)
        val alpha = opacity * 255 / 100
        val base = when (prefs.getString("island_color", "black")) {
            "graphite" -> Color.rgb(38, 38, 42)
            "blue" -> Color.rgb(20, 45, 80)
            else -> Color.BLACK
        }
        val color = Color.argb(alpha, Color.red(base), Color.green(base), Color.blue(base))
        val scale = prefs.getInt("island_size", 100).coerceIn(80, 120) / 100f
        val corner = when (prefs.getString("corner_style", "round")) {
            "soft" -> 20
            "normal" -> 28
            else -> 38
        }
        val animate = prefs.getBoolean("animations", true)

        // Reuse the same overlay window to prevent flicker and position jumps.
        val isNew = island == null
        val root = island ?: LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            this.alpha = 1f
            elevation = dp(9).toFloat()
            setPadding(dp(12), dp(5), dp(12), dp(5))
        }
        root.removeAllViews()
        root.background = GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(corner).toFloat()
        }
        root.minimumHeight = dp(38)
        root.alpha = 1f

        val first = active.firstOrNull()
        root.setOnClickListener {
            expanded = !expanded
            render()
        }
        if (first == null) {
            root.addView(TextView(this).apply {
                text = "●"
                setTextColor(Color.WHITE)
                textSize = 13f
            })
            root.addView(TextView(this).apply {
                text = "  Dynamic Island"
                setTextColor(Color.WHITE)
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
            })
        } else {
            val icon = ImageView(this).apply {
                setImageDrawable(first.notification.smallIcon?.loadDrawable(this@IslandNotificationService))
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            root.addView(icon, LinearLayout.LayoutParams(dp(22), dp(22)))
            val textColumn = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), 0, dp(8), 0)
            }
            val extras = first.notification.extras
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
                ?.takeIf { it.isNotBlank() } ?: appName(first.packageName)
            val message = if (isMedia(first)) {
                listOfNotNull(
                    extras.getCharSequence("android.title")?.toString(),
                    extras.getCharSequence("android.text")?.toString()
                ).distinct().joinToString(" · ").takeIf { it.isNotBlank() } ?: appName(first.packageName)
            } else extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
            textColumn.addView(TextView(this).apply {
                text = title
                setTextColor(Color.WHITE)
                textSize = 12f * scale
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                maxLines = 1
            })
            if (message.isNotBlank() && message != title) textColumn.addView(TextView(this).apply {
                text = message
                setTextColor(Color.LTGRAY)
                textSize = 10f * scale
                maxLines = 1
            })
            root.addView(textColumn, LinearLayout.LayoutParams(0, -2, 1f))
            if (isMedia(first)) {
                root.addView(TextView(this).apply {
                    text = "♫"
                    textSize = 19f
                    setTextColor(Color.WHITE)
                    gravity = Gravity.CENTER
                }, LinearLayout.LayoutParams(dp(26), dp(30)))
                if (expanded) {
                    val actions = first.notification.actions.orEmpty()
                    val controls = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER
                    }
                    actions.take(3).forEach { action ->
                        controls.addView(TextView(this).apply {
                            text = when {
                                action.title?.toString()?.contains("next", true) == true ||
                                    action.title?.toString()?.contains("впер", true) == true -> "»"
                                action.title?.toString()?.contains("previous", true) == true ||
                                    action.title?.toString()?.contains("назад", true) == true -> "«"
                                else -> "▶Ⅱ"
                            }
                            setTextColor(Color.WHITE)
                            textSize = 17f
                            gravity = Gravity.CENTER
                            setPadding(dp(9), dp(4), dp(9), dp(4))
                            setOnClickListener {
                                try { action.actionIntent?.send() } catch (_: PendingIntent.CanceledException) {}
                            }
                        })
                    }
                    root.addView(controls, LinearLayout.LayoutParams(-2, dp(34)).apply { marginStart = dp(4) })
                }
            } else if (expanded) {
                val open = first.notification.contentIntent
                root.addView(TextView(this).apply {
                    text = "Открыть"
                    setTextColor(Color.WHITE)
                    textSize = 11f
                    setPadding(dp(8), dp(4), dp(8), dp(4))
                    setOnClickListener { try { open?.send() } catch (_: PendingIntent.CanceledException) {} }
                })
            }
        }

        if (active.size > 1) {
            active.drop(1).forEach { sbn ->
                val dot = ImageView(this).apply {
                    setImageDrawable(packageManager.getApplicationIcon(sbn.packageName))
                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.rgb(42, 42, 45))
                    }
                    setPadding(dp(6), dp(6), dp(6), dp(6))
                    contentDescription = appName(sbn.packageName)
                }
                root.addView(dot, LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginStart = dp(5) })
            }
        }

        val expandedWidth = if (expanded) 330 else if (first == null) 118 else 230 + (active.size - 1) * 34
        val params = (root.layoutParams as? WindowManager.LayoutParams) ?: WindowManager.LayoutParams(
            dp(118), WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            android.graphics.PixelFormat.TRANSLUCENT
        )
        params.width = dp(expandedWidth.coerceAtMost(300))
        params.height = WindowManager.LayoutParams.WRAP_CONTENT
        params.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        params.x = 0
        params.y = 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        island = root
        try {
            if (isNew) manager.addView(root, params) else manager.updateViewLayout(root, params)
        } catch (_: Exception) {
            if (isNew) island = null
        }
    }

    private fun appName(packageId: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageId, 0)).toString()
    } catch (_: Exception) { "Уведомление" }

    private fun hide() {
        val old = island ?: return
        island = null
        if (prefs.getBoolean("animations", true)) {
            old.animate().alpha(0f).setDuration(170)
                .withEndAction { try { wm?.removeView(old) } catch (_: Exception) {} }.start()
        } else {
            try { wm?.removeView(old) } catch (_: Exception) {}
        }
    }

    private fun removeNow() {
        val old = island ?: return
        island = null
        old.animate().cancel()
        try { wm?.removeViewImmediate(old) } catch (_: Exception) {}
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        try { unregisterReceiver(settingsReceiver) } catch (_: Exception) {}
        removeNow()
        synchronized(notifications) { notifications.clear() }
        super.onDestroy()
    }
}
