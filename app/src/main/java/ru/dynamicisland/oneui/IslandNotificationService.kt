package ru.dynamicisland.oneui

import android.animation.LayoutTransition
import android.animation.ValueAnimator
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
    private var lastWidth = 0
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
            getActiveNotifications()?.forEach { if (isAllowed(it)) notifications[it.packageName] = it }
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
        synchronized(notifications) { notifications[sbn.packageName] = sbn; trimLocked() }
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
        if (active.isEmpty() && mode != "always") { expanded = false; hide(); return }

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
        val first = active.firstOrNull()
        val media = first?.let { isMedia(it) } == true

        val isNew = island == null
        val root = island ?: LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(4), dp(10), dp(4))
            elevation = dp(10).toFloat()
            clipToPadding = false
            layoutTransition = LayoutTransition().apply {
                setDuration(if (animate) 190 else 0)
            }
        }
        root.removeAllViews()
        root.background = GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(corner).toFloat()
        }
        root.minimumHeight = dp(34)
        root.alpha = 1f
        root.setOnClickListener {
            expanded = !expanded
            render()
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(26)
        }
        if (first == null) {
            header.addView(TextView(this).apply {
                text = "●"
                setTextColor(Color.WHITE)
                textSize = 12f
            })
            header.addView(TextView(this).apply {
                text = "  Dynamic Island"
                setTextColor(Color.WHITE)
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
            })
        } else {
            val icon = ImageView(this).apply {
                try { setImageDrawable(first.notification.smallIcon?.loadDrawable(this@IslandNotificationService)) }
                catch (_: Exception) { setImageDrawable(packageManager.getApplicationIcon(first.packageName)) }
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            header.addView(icon, LinearLayout.LayoutParams(dp(20), dp(20)))
            val extras = first.notification.extras
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
                ?.takeIf { it.isNotBlank() } ?: appName(first.packageName)
            val subtitle = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
            val titleColumn = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(7), 0, dp(5), 0)
            }
            titleColumn.addView(TextView(this).apply {
                text = title
                setTextColor(Color.WHITE)
                textSize = 11f * scale
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            if (expanded && subtitle.isNotBlank() && subtitle != title) {
                titleColumn.addView(TextView(this).apply {
                    text = subtitle
                    setTextColor(Color.LTGRAY)
                    textSize = 9f
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
            }
            header.addView(titleColumn, LinearLayout.LayoutParams(0, -2, 1f))
            if (media) {
                header.addView(TextView(this).apply {
                    text = "♫"
                    textSize = 17f
                    setTextColor(Color.WHITE)
                    gravity = Gravity.CENTER
                }, LinearLayout.LayoutParams(dp(24), dp(24)))
            } else if (expanded) {
                header.addView(TextView(this).apply {
                    text = "Открыть"
                    setTextColor(Color.WHITE)
                    textSize = 10f
                    setPadding(dp(5), dp(5), dp(5), dp(5))
                    setOnClickListener { sendIntent(first.notification.contentIntent) }
                })
            }
        }
        root.addView(header, LinearLayout.LayoutParams(-1, -2))

        if (expanded) {
            if (media && first != null) {
                root.addView(View(this).apply { setBackgroundColor(Color.rgb(65, 65, 68)) },
                    LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(5); bottomMargin = dp(4) })
                val actions = first.notification.actions.orEmpty()
                val controls = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                }
                val usable = actions.filter { it.actionIntent != null }.take(3)
                if (usable.isEmpty()) {
                    controls.addView(TextView(this).apply {
                        text = "Открой приложение, чтобы управлять воспроизведением"
                        textSize = 10f
                        setTextColor(Color.LTGRAY)
                        gravity = Gravity.CENTER
                    })
                } else {
                    usable.forEachIndexed { index, action ->
                        val label = action.title?.toString().orEmpty()
                        val glyph = when {
                            label.contains("next", true) || label.contains("впер", true) -> "»"
                            label.contains("previous", true) || label.contains("назад", true) -> "«"
                            label.contains("pause", true) || label.contains("пау", true) -> "Ⅱ"
                            label.contains("play", true) || label.contains("восп", true) -> "▶"
                            index == 0 -> "«"
                            index == 1 -> "▶Ⅱ"
                            else -> "»"
                        }
                        controls.addView(TextView(this).apply {
                            text = glyph
                            textSize = if (glyph == "▶Ⅱ") 19f else 23f
                            typeface = Typeface.DEFAULT_BOLD
                            setTextColor(Color.WHITE)
                            gravity = Gravity.CENTER
                            background = rounded(Color.rgb(42, 42, 46), 24)
                            setOnClickListener { sendIntent(action.actionIntent) }
                        }, LinearLayout.LayoutParams(dp(48), dp(38)).apply {
                            marginStart = dp(8); marginEnd = dp(8)
                        })
                    }
                }
                root.addView(controls, LinearLayout.LayoutParams(-1, dp(42)))
                root.addView(TextView(this).apply {
                    text = "Управление воспроизведением"
                    textSize = 9f
                    setTextColor(Color.GRAY)
                    gravity = Gravity.CENTER
                }, LinearLayout.LayoutParams(-1, dp(14)))
            } else if (first != null) {
                val text = first.notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
                if (text.isNotBlank()) root.addView(TextView(this).apply {
                    this.text = text
                    textSize = 10f
                    setTextColor(Color.LTGRAY)
                    setPadding(dp(26), dp(3), dp(4), dp(5))
                    maxLines = 2
                })
            }
        }

        if (active.size > 1 && !expanded) {
            active.drop(1).forEach { sbn ->
                val dot = ImageView(this).apply {
                    setImageDrawable(packageManager.getApplicationIcon(sbn.packageName))
                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.rgb(42, 42, 45)) }
                    setPadding(dp(5), dp(5), dp(5), dp(5))
                }
                header.addView(dot, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginStart = dp(4) })
            }
        }

        val targetWidth = dp(if (expanded) 292 else if (first == null) 118 else 154 + (active.size - 1) * 25)
        val params = (root.layoutParams as? WindowManager.LayoutParams) ?: WindowManager.LayoutParams(
            targetWidth, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            android.graphics.PixelFormat.TRANSLUCENT
        )
        params.width = if (isNew || !animate) targetWidth else lastWidth.takeIf { it > 0 } ?: targetWidth
        params.height = WindowManager.LayoutParams.WRAP_CONTENT
        params.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        params.x = 0
        params.y = 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        island = root
        try {
            if (isNew) {
                root.scaleX = if (animate) 0.88f else 1f
                root.scaleY = if (animate) 0.88f else 1f
                manager.addView(root, params)
                if (animate) root.animate().scaleX(1f).scaleY(1f).setDuration(210).start()
            } else {
                manager.updateViewLayout(root, params)
                if (animate && lastWidth != targetWidth) {
                    ValueAnimator.ofInt(params.width, targetWidth).apply {
                        duration = 190
                        addUpdateListener { value ->
                            params.width = value.animatedValue as Int
                            try { manager.updateViewLayout(root, params) } catch (_: Exception) {}
                        }
                        start()
                    }
                } else {
                    params.width = targetWidth
                    manager.updateViewLayout(root, params)
                }
                if (animate) root.animate().scaleX(1f).scaleY(1f).setDuration(190).start()
            }
            lastWidth = targetWidth
        } catch (_: Exception) {
            if (isNew) island = null
        }
    }

    private fun sendIntent(intent: PendingIntent?) {
        try { intent?.send() } catch (_: PendingIntent.CanceledException) {}
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun appName(packageId: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageId, 0)).toString()
    } catch (_: Exception) { "Уведомление" }

    private fun hide() {
        val old = island ?: return
        island = null
        lastWidth = 0
        if (prefs.getBoolean("animations", true)) {
            old.animate().alpha(0f).scaleX(0.9f).scaleY(0.9f).setDuration(160)
                .withEndAction { try { wm?.removeView(old) } catch (_: Exception) {} }.start()
        } else {
            try { wm?.removeView(old) } catch (_: Exception) {}
        }
    }

    private fun removeNow() {
        val old = island ?: return
        island = null
        lastWidth = 0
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
