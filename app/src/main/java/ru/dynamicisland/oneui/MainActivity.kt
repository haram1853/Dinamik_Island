package ru.dynamicisland.oneui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("island_settings", Context.MODE_PRIVATE) }
    private lateinit var appList: LinearLayout
    private lateinit var searchField: EditText
    private var installedApps: List<ApplicationInfo> = emptyList()

    private val backgroundColor = Color.rgb(10, 10, 10)
    private val panelColor = Color.rgb(29, 29, 29)
    private val textColor = Color.WHITE
    private val secondaryColor = Color.rgb(175, 175, 175)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = backgroundColor
        window.navigationBarColor = backgroundColor

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(20), dp(18), dp(16))
            setBackgroundColor(backgroundColor)
        }
        root.addView(TextView(this).apply {
            text = "Dynamic Island"
            textSize = 28f
            setTextColor(textColor)
            typeface = Typeface.DEFAULT_BOLD
        })
        root.addView(TextView(this).apply {
            text = "Персонализация в стиле One UI"
            textSize = 14f
            setTextColor(secondaryColor)
            setPadding(0, dp(5), 0, dp(16))
        })

        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(buildCustomizationPanel())

        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(actionButton("Доступ к уведомлениям") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        actions.addView(actionButton("Поверх окон") {
            if (Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Разрешение уже выдано", Toast.LENGTH_SHORT).show()
            } else {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }
        }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(8) })
        content.addView(actions)

        searchField = EditText(this).apply {
            hint = "Поиск приложений"
            setSingleLine(true)
            textSize = 15f
            setTextColor(textColor)
            setHintTextColor(secondaryColor)
            setPadding(dp(14), 0, dp(14), 0)
            background = rounded(panelColor, 18)
            addTextChangedListener(SimpleTextWatcher { renderApps(it) })
        }
        content.addView(searchField, LinearLayout.LayoutParams(-1, dp(50)).apply {
            topMargin = dp(18)
            bottomMargin = dp(12)
        })
        content.addView(sectionTitle("ПРИЛОЖЕНИЯ НА УСТРОЙСТВЕ"))
        appList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(panelColor, 22)
            setPadding(dp(12), dp(4), dp(12), dp(4))
        }
        content.addView(appList)
        val scroll = ScrollView(this).apply { isFillViewport = false }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        loadApps()
    }

    private fun buildCustomizationPanel(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(panelColor, 24)
            setPadding(dp(16), dp(14), dp(16), dp(16))
        }
        card.addView(sectionTitle("ПРЕДПРОСМОТР"))
        val preview = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(14))
        }
        preview.addView(TextView(this).apply {
            text = "  ●  Dynamic Island  "
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(11), dp(18), dp(11))
            background = rounded(Color.BLACK, 30)
            elevation = dp(8).toFloat()
        })
        card.addView(preview)
        card.addView(sectionTitle("РЕЖИМ РАБОТЫ"))
        card.addView(label("Когда показывать островок"))
        card.addView(choiceRow(
            listOf("Всегда" to "always", "Уведомления" to "notifications", "Медиа" to "media"),
            prefs.getString("show_mode", "notifications") ?: "notifications",
            "show_mode"
        ))
        card.addView(label("Форма островка"))
        card.addView(choiceRow(
            listOf("Пилюля" to "pill", "Компактная" to "compact", "Широкая" to "wide"),
            prefs.getString("island_shape", "pill") ?: "pill",
            "island_shape"
        ))
        card.addView(label("Расположение по горизонтали"))
        card.addView(choiceRow(
            listOf("Слева" to "left", "По центру" to "center", "Справа" to "right"),
            prefs.getString("island_alignment", "center") ?: "center",
            "island_alignment"
        ))
        card.addView(label("Цвет"))
        card.addView(choiceRow(
            listOf("Чёрный" to "black", "Графит" to "graphite", "Фиолетовый" to "purple", "Синий" to "blue"),
            prefs.getString("island_color", "black") ?: "black",
            "island_color"
        ))
        card.addView(label("Прозрачность"))
        card.addView(settingSeekBar(100, prefs.getInt("island_opacity", 100), { "Непрозрачность: $it%" }, "island_opacity", 20))
        card.addView(label("Интенсивность свечения"))
        card.addView(settingSeekBar(20, prefs.getInt("island_glow", 5), { "Свечение: $it / 20" }, "island_glow"))
        card.addView(label("Размер"))
        card.addView(settingSeekBar(30, prefs.getInt("island_size", 12), { "Масштаб: ${it + 85}%" }, "island_size"))
        card.addView(label("Положение по высоте"))
        card.addView(settingSeekBar(60, prefs.getInt("island_offset", 3).coerceIn(0, 60), { "Отступ сверху: $it dp" }, "island_offset"))
        card.addView(label("Сколько приложений показывать одновременно"))
        card.addView(choiceRow(
            listOf("1 приложение" to "1", "2 приложения" to "2", "3 приложения" to "3"),
            prefs.getInt("max_apps", 2).toString(),
            "max_apps"
        ))
        card.addView(Switch(this).apply {
            text = "Плавные анимации"
            textSize = 14f
            setTextColor(textColor)
            isChecked = prefs.getBoolean("animations", true)
            setOnCheckedChangeListener { _, checked -> save("animations", checked) }
        })
        card.addView(TextView(this).apply {
            text = "Режим «Медиа» реагирует на уведомления музыкальных и других медиаплееров. Если приложение не отправляет такое уведомление, островок его не определит."
            textSize = 11f
            setTextColor(secondaryColor)
            setPadding(0, dp(8), 0, 0)
        })
        return card
    }

    private fun choiceRow(items: List<Pair<String, String>>, selected: String, key: String): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        items.forEachIndexed { index, item ->
            val active = item.second == selected
            val chip = TextView(this).apply {
                text = item.first
                textSize = if (items.size > 3) 10f else 11f
                gravity = Gravity.CENTER
                setTextColor(if (active) Color.WHITE else secondaryColor)
                setPadding(dp(5), dp(11), dp(5), dp(11))
                background = rounded(if (active) Color.rgb(55, 91, 150) else Color.rgb(42, 42, 45), 14)
                setOnClickListener {
                    val editor = prefs.edit()
                    when (key) {
                        "max_apps" -> editor.putInt(key, item.second.toInt())
                        else -> editor.putString(key, item.second)
                    }
                    editor.apply()
                    notifyService()
                    recreate()
                }
            }
            row.addView(chip, LinearLayout.LayoutParams(0, dp(42), 1f).apply {
                if (index > 0) marginStart = dp(5)
            })
        }
        return row
    }

    private fun settingSeekBar(
        max: Int,
        current: Int,
        summary: (Int) -> String,
        key: String,
        min: Int = 0
    ): View {
        val wrapper = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val valueText = TextView(this).apply {
            text = summary(current)
            textSize = 12f
            setTextColor(secondaryColor)
        }
        wrapper.addView(valueText)
        wrapper.addView(SeekBar(this).apply {
            this.max = max - min
            progress = (current - min).coerceIn(0, max - min)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                    val actual = value + min
                    valueText.text = summary(actual)
                    if (fromUser) save(key, actual)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        })
        return wrapper
    }

    private fun save(key: String, value: Int) {
        prefs.edit().putInt(key, value).apply()
        notifyService()
    }

    private fun save(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
        notifyService()
    }

    private fun notifyService() {
        sendBroadcast(Intent("ru.dynamicisland.oneui.SETTINGS_CHANGED").setPackage(packageName))
    }

    private fun label(value: String) = TextView(this).apply {
        text = value
        textSize = 13f
        setTextColor(textColor)
        setPadding(0, dp(13), 0, dp(4))
    }

    private fun sectionTitle(value: String) = TextView(this).apply {
        text = value
        textSize = 11f
        letterSpacing = 0.08f
        setTextColor(secondaryColor)
        setPadding(0, dp(2), 0, dp(7))
    }

    override fun onResume() {
        super.onResume()
        if (::appList.isInitialized) renderApps(searchField.text.toString())
    }

    private fun loadApps() {
        installedApps = packageManager.getInstalledApplications(0)
            .filter { it.packageName != packageName && packageManager.getLaunchIntentForPackage(it.packageName) != null }
            .sortedBy { packageManager.getApplicationLabel(it).toString().lowercase() }
        renderApps("")
    }

    private fun renderApps(query: String) {
        if (!::appList.isInitialized) return
        appList.removeAllViews()
        val filtered = installedApps.filter {
            packageManager.getApplicationLabel(it).toString().contains(query, ignoreCase = true)
        }
        if (filtered.isEmpty()) {
            appList.addView(TextView(this).apply {
                text = "Ничего не найдено"
                setTextColor(secondaryColor)
                setPadding(dp(12), dp(20), dp(12), dp(20))
            })
            return
        }
        filtered.forEachIndexed { index, app ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(6), dp(10), dp(4), dp(10))
            }
            row.addView(ImageView(this).apply {
                setImageDrawable(packageManager.getApplicationIcon(app))
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = "Иконка приложения"
            }, LinearLayout.LayoutParams(dp(42), dp(42)))
            val appName = packageManager.getApplicationLabel(app).toString()
            row.addView(TextView(this).apply {
                text = appName
                textSize = 16f
                setTextColor(textColor)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(dp(12), 0, dp(6), 0)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(Switch(this).apply {
                isChecked = prefs.getBoolean(app.packageName, true)
                contentDescription = "Показывать уведомления: $appName"
                setOnCheckedChangeListener { _, checked ->
                    prefs.edit().putBoolean(app.packageName, checked).apply()
                    notifyService()
                }
            })
            appList.addView(row)
            if (index != filtered.lastIndex) appList.addView(View(this).apply {
                setBackgroundColor(Color.rgb(65, 65, 65))
            }, LinearLayout.LayoutParams(-1, dp(1)).apply {
                topMargin = dp(2)
                bottomMargin = dp(2)
            })
        }
    }

    private fun actionButton(label: String, action: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            textSize = 12f
            setTextColor(textColor)
            background = rounded(Color.rgb(48, 48, 48), 16)
            setOnClickListener { action() }
        }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}

private class SimpleTextWatcher(private val changed: (String) -> Unit) : android.text.TextWatcher {
    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
        changed(s?.toString().orEmpty())
    }
    override fun afterTextChanged(s: android.text.Editable?) = Unit
}
