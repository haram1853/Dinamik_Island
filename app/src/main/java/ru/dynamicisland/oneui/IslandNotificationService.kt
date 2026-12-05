package ru.dynamicisland.oneui

import android.animation.LayoutTransition
import android.animation.ValueAnimator
import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.Gravity
import android.view.MotionEvent
import android.view.animation.PathInterpolator
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

class IslandNotificationService : NotificationListenerService() {
    private val handler = Handler(Looper.getMainLooper())
    private var wm: WindowManager? = null
    private var island: LinearLayout? = null
    private var islandWindow: LinearLayout? = null
    private var expanded = false
    private var expandedPackage: String? = null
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
        val selected = prefs.getString("selected_apps", "").orEmpty().split("|").filter { it.isNotBlank() }
        val max = (selected.size.takeIf { it > 0 } ?: prefs.getInt("max_apps", 2)).coerceIn(1, 3)
        while (notifications.size > max) notifications.remove(notifications.keys.first())
    }

    private fun render() {
        val manager = wm ?: return
        if (!Settings.canDrawOverlays(this)) { removeNow(); return }
        val mode = prefs.getString("display_mode", "events") ?: "events"
        val max = prefs.getInt("max_apps", 2).coerceIn(1, 3)
        val chosenApps = prefs.getString("selected_apps", "").orEmpty().split("|").filter { it.isNotBlank() }.take(3)
        val active = synchronized(notifications) {
            val available = notifications.values.filter { isAllowed(it) && (mode != "media" || isMedia(it)) }
            if (chosenApps.isNotEmpty()) chosenApps.mapNotNull { pkg -> available.firstOrNull { it.packageName == pkg } }
            else available.takeLast(max)
        }
        if (active.isEmpty() && mode != "always") { expanded = false; hide(); return }

        val opacity = prefs.getInt("island_opacity", 100).coerceIn(30, 100)
        val alpha = opacity * 255 / 100
        // Frosted-glass surface: a translucent milky layer with system blur behind it.
        // Fully opaque black island.
        val color = Color.BLACK
        val smooth = PathInterpolator(0.20f, 0.80f, 0.20f, 1.0f)
        val scale = prefs.getInt("island_size", 100).coerceIn(80, 120) / 100f
        val corner = when (prefs.getString("corner_style", "round")) {
            "soft" -> 20
            "normal" -> 28
            else -> 38
        }
        val animate = prefs.getBoolean("animations", true)
        val first = active.firstOrNull { it.packageName == expandedPackage } ?: active.firstOrNull()
        val media = first?.let { isMedia(it) } == true

        val isNew = islandWindow == null
        val root = island ?: LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(7), dp(12), dp(7))
            elevation = dp(10).toFloat()
            clipToPadding = false
            layoutTransition = LayoutTransition().apply {
                setDuration(if (animate) 190 else 0)
            }
        }
        root.removeAllViews()
        root.background = GradientDrawable().apply {
            setColor(color)
            setStroke(dp(1), Color.argb(72, 255, 255, 255))
            cornerRadius = dp(corner).toFloat()
        }
        root.minimumHeight = dp(32)
        root.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        root.clipToOutline = true
        root.alpha = 1f
        root.setOnClickListener {
            expanded = !expanded
            if (!expanded) expandedPackage = null
            render()
        }
        root.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE && expanded) {
                expanded = false
                render()
                true
            } else false
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(26)
        }
        if (first == null) {
            header.addView(TextView(this).apply {
                text = "●"
                setTextColor(Color.rgb(245, 247, 250))
                textSize = 12f
            })
            header.addView(TextView(this).apply {
                text = "  Dynamic Island"
                setTextColor(Color.rgb(245, 247, 250))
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
                setTextColor(Color.rgb(245, 247, 250))
                textSize = 11f * scale
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            if (expanded && subtitle.isNotBlank() && subtitle != title) {
                titleColumn.addView(TextView(this).apply {
                    text = subtitle
                    setTextColor(Color.rgb(190, 195, 204))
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
                    setTextColor(Color.rgb(245, 247, 250))
                    gravity = Gravity.CENTER
                }, LinearLayout.LayoutParams(dp(24), dp(24)))
            } else if (expanded) {
                header.addView(TextView(this).apply {
                    text = "Открыть"
                    setTextColor(Color.rgb(245, 247, 250))
                    textSize = 10f
                    setPadding(dp(5), dp(5), dp(5), dp(5))
                    setOnClickListener { sendIntent(first.notification.contentIntent) }
                })
            }
        }
        root.addView(header, LinearLayout.LayoutParams(-1, -2))

        if (expanded) {
            if (media && first != null) {
                val controller = activeMediaController(first.packageName)
                val metadata = controller?.metadata
                val trackTitle = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
                    ?.takeIf { it.isNotBlank() }
                    ?: first.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
                    ?: "Сейчас играет"
                val artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                    ?: metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                    ?: first.notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
                val artwork = metadata?.getBitmap(MediaMetadata.METADATA_KEY_ART)
                    ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                    ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
                val details = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(3), dp(6), dp(3), dp(3))
                }
                val cover = ImageView(this).apply {
                    if (artwork != null) setImageBitmap(artwork)
                    else setImageDrawable(first.notification.smallIcon?.loadDrawable(this@IslandNotificationService))
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = rounded(Color.rgb(48, 48, 52), 10)
                    clipToOutline = true
                }
                details.addView(cover, LinearLayout.LayoutParams(dp(48), dp(48)))
                val track = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), 0, dp(5), 0)
                }
                track.addView(TextView(this).apply {
                    text = trackTitle
                    textSize = 12f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.rgb(245, 247, 250))
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
                track.addView(TextView(this).apply {
                    text = artist
                    textSize = 10f
                    setTextColor(Color.rgb(190, 195, 204))
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
                details.addView(track, LinearLayout.LayoutParams(0, -2, 1f))
                root.addView(details, LinearLayout.LayoutParams(-1, dp(54)))

                val duration = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
                val playback = controller?.playbackState
                if (duration > 0L) {
                    val seek = SeekBar(this).apply {
                        setMax(1000)
                        progress = ((playback?.position ?: 0L).coerceIn(0L, duration) * 1000L / duration).toInt()
                        progressTintList = android.content.res.ColorStateList.valueOf(Color.rgb(245, 247, 250))
                        thumbTintList = android.content.res.ColorStateList.valueOf(Color.rgb(245, 247, 250))
                    }
                    var userSeeking = false
                    seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onStartTrackingTouch(bar: SeekBar?) { userSeeking = true }
                        override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {}
                        override fun onStopTrackingTouch(bar: SeekBar?) {
                            userSeeking = false
                            val target = duration * (bar?.progress ?: 0) / 1000L
                            try { controller?.transportControls?.seekTo(target) } catch (_: Exception) {}
                        }
                    })
                    root.addView(seek, LinearLayout.LayoutParams(-1, dp(30)).apply {
                        marginStart = dp(9); marginEnd = dp(9)
                    })
                    val time = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    time.addView(TextView(this).apply {
                        text = formatTime(playback?.position ?: 0L)
                        textSize = 9f
                        setTextColor(Color.rgb(155, 161, 171))
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    time.addView(TextView(this).apply {
                        text = "-${formatTime((duration - (playback?.position ?: 0L)).coerceAtLeast(0L))}"
                        textSize = 9f
                        setTextColor(Color.rgb(155, 161, 171))
                        gravity = Gravity.END
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    root.addView(time, LinearLayout.LayoutParams(-1, dp(14)))
                }

                root.addView(View(this).apply { setBackgroundColor(Color.rgb(65, 65, 68)) },
                    LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(4); bottomMargin = dp(5) })
                val actions = first.notification.actions.orEmpty()
                val controls = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                }
                val usable = actions.filter { it.actionIntent != null }.take(3)
                if (usable.isEmpty() && controller == null) {
                    controls.addView(TextView(this).apply {
                        text = "Медиакнопки недоступны в этом приложении"
                        textSize = 10f
                        setTextColor(Color.rgb(190, 195, 204))
                        gravity = Gravity.CENTER
                    })
                } else {
                    val prev = TextView(this).apply {
                        text = "«"
                        textSize = 23f
                        setTextColor(Color.rgb(245, 247, 250))
                        gravity = Gravity.CENTER
                        setOnClickListener {
                            try { controller?.transportControls?.skipToPrevious() } catch (_: Exception) {}
                            if (controller == null) usable.firstOrNull()?.let { sendIntent(it.actionIntent) }
                        }
                    }
                    val playing = playback?.state == PlaybackState.STATE_PLAYING
                    val play = TextView(this).apply {
                        text = if (playing) "Ⅱ" else "▶"
                        textSize = 20f
                        setTextColor(Color.rgb(245, 247, 250))
                        gravity = Gravity.CENTER
                        background = rounded(Color.rgb(45, 45, 49), 24)
                        setOnClickListener {
                            try {
                                if (playing) controller?.transportControls?.pause()
                                else controller?.transportControls?.play()
                            } catch (_: Exception) {}
                            if (controller == null) usable.getOrNull(1)?.let { sendIntent(it.actionIntent) }
                        }
                    }
                    val next = TextView(this).apply {
                        text = "»"
                        textSize = 23f
                        setTextColor(Color.rgb(245, 247, 250))
                        gravity = Gravity.CENTER
                        setOnClickListener {
                            try { controller?.transportControls?.skipToNext() } catch (_: Exception) {}
                            if (controller == null) usable.lastOrNull()?.let { sendIntent(it.actionIntent) }
                        }
                    }
                    listOf(prev, play, next).forEach { button ->
                        controls.addView(button, LinearLayout.LayoutParams(dp(52), dp(40)).apply {
                            marginStart = dp(9); marginEnd = dp(9)
                        })
                    }
                }
                root.addView(controls, LinearLayout.LayoutParams(-1, dp(42)))
                root.addView(TextView(this).apply {
                    text = "Управление воспроизведением"
                    textSize = 9f
                    setTextColor(Color.rgb(112, 116, 124))
                    gravity = Gravity.CENTER
                }, LinearLayout.LayoutParams(-1, dp(14)))
            } else if (first != null) {
                val text = first.notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
                if (text.isNotBlank()) root.addView(TextView(this).apply {
                    this.text = text
                    textSize = 10f
                    setTextColor(Color.rgb(190, 195, 204))
                    setPadding(dp(26), dp(3), dp(4), dp(5))
                    maxLines = 2
                })
            }
        }

        val shell = islandWindow ?: LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
        }
        shell.removeAllViews()
        shell.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE && expanded) {
                expanded = false
                expandedPackage = null
                render()
                true
            } else false
        }
        fun appBubble(sbn: StatusBarNotification): View = ImageView(this).apply {
            try { setImageDrawable(packageManager.getApplicationIcon(sbn.packageName)) } catch (_: Exception) {}
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.BLACK)
                setStroke(dp(1), Color.argb(85, 255, 255, 255))
            }
            setPadding(dp(7), dp(7), dp(7), dp(7))
            elevation = dp(8).toFloat()
            contentDescription = appName(sbn.packageName)
            setOnClickListener {
                expandedPackage = sbn.packageName
                expanded = true
                render()
            }
        }
        if (!expanded && active.size >= 3) {
            shell.addView(appBubble(active[2]), LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(2) })
        }
        shell.addView(root, LinearLayout.LayoutParams(dp(if (expanded) 276 else if (first == null) 106 else 140), -2))
        if (!expanded && active.size >= 2) {
            shell.addView(appBubble(active[1]), LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginStart = dp(2) })
        }
        val sideCount = if (expanded) 0 else (active.size - 1).coerceIn(0, 2)
        val targetWidth = dp(if (expanded) 276 else if (first == null) 106 else 140) + sideCount * dp(46)
        val params = (shell.layoutParams as? WindowManager.LayoutParams) ?: WindowManager.LayoutParams(
            targetWidth, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            android.graphics.PixelFormat.TRANSLUCENT
        )
        params.width = if (isNew || !animate) targetWidth else lastWidth.takeIf { it > 0 } ?: targetWidth
        params.height = WindowManager.LayoutParams.WRAP_CONTENT
        params.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        params.x = 0
        params.y = -dp(160)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            params.setBlurBehindRadius(dp(26))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            params.layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        island = root
        islandWindow = shell
        try {
            if (isNew) {
                shell.alpha = if (animate) 0.72f else 1f
                shell.scaleX = if (animate) 0.92f else 1f
                shell.scaleY = if (animate) 0.92f else 1f
                manager.addView(shell, params)
                if (animate) shell.animate().alpha(1f).scaleX(1f).scaleY(1f)
                     .setInterpolator(smooth).setDuration(680).withLayer().start()
            } else {
                manager.updateViewLayout(shell, params)
                if (animate && lastWidth != targetWidth) {
                    ValueAnimator.ofInt(params.width, targetWidth).apply {
                        duration = 680
                        interpolator = smooth
                        addUpdateListener { value ->
                            params.width = value.animatedValue as Int
                            try { manager.updateViewLayout(shell, params) } catch (_: Exception) {}
                        }
                        start()
                    }
                } else {
                    params.width = targetWidth
                    manager.updateViewLayout(shell, params)
                }
                if (animate) {
                    shell.alpha = 0.88f
                    shell.scaleX = 0.97f
                    shell.scaleY = 0.97f
                    shell.animate().alpha(1f).scaleX(1f).scaleY(1f)
                         .setInterpolator(smooth).setDuration(600).withLayer().start()
                }
            }
            lastWidth = targetWidth
        } catch (_: Exception) {
            if (isNew) { island = null; islandWindow = null }
        }
    }

    private fun activeMediaController(packageId: String): MediaController? {
        return try {
            val manager = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            manager.getActiveSessions(ComponentName(this, IslandNotificationService::class.java))
                .firstOrNull { it.packageName == packageId }
        } catch (_: Exception) { null }
    }

    private fun formatTime(milliseconds: Long): String {
        val total = (milliseconds / 1000L).coerceAtLeast(0L)
        return "%d:%02d".format(total / 60L, total % 60L)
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
        val old = islandWindow ?: return
        island = null
        islandWindow = null
        expandedPackage = null
        lastWidth = 0
        if (prefs.getBoolean("animations", true)) {
            old.animate().alpha(0f).scaleX(0.9f).scaleY(0.9f).setDuration(220)
                .setInterpolator(PathInterpolator(0.20f, 0.80f, 0.20f, 1.0f))
                .withEndAction { try { wm?.removeView(old) } catch (_: Exception) {} }.start()
        } else {
            try { wm?.removeView(old) } catch (_: Exception) {}
        }
    }

    private fun removeNow() {
        val old = islandWindow ?: return
        island = null
        islandWindow = null
        expandedPackage = null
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
