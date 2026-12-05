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
            textSize = 27f
            setTextColor(textColor)
            typeface = Typeface.DEFAULT_BOLD
        })
        root.addView(TextView(this).apply {
            text = "Настрой внешний вид островка"
            textSize = 15f
            setTextColor(secondaryColor)
            setPadding(0, dp(5), 0, dp(14))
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
            topMargin = dp(16)
            bottomMargin = dp(12)
        })

        content.addView(TextView(this).apply {
            text = "ПРИЛОЖЕНИЯ НА УСТРОЙСТВЕ"
            textSize = 12f
            letterSpacing = 0.08f
            setTextColor(secondaryColor)
            setPadding(dp(4), dp(8), 0, dp(8))
        })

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
            background = rounded(panelColor, 22)
            setPadding(dp(14), dp(12), dp(14), dp(14))
        }
        card.addView(sectionTitle("ВНЕШНИЙ ВИД"))

        card.addView(label("Цвет островка"))
        val colors = listOf(
            "Чёрный" to "black",
            "Графит" to "graphite",
            "Фиолетовый" to "purple",
            "Синий" to "blue"
        )
        val colorRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        colors.forEach { (name, value) ->
            val chip = TextView(this).apply {
                text = name
                textSize = 11f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setPadding(dp(8), dp(10), dp(8), dp(10))
                background = rounded(colorFor(value), 14)
                setOnClickListener {
                    prefs.edit().putString("island_color", value).apply()
                    Toast.makeText(this@MainActivity, "Цвет сохранён", Toast.LENGTH_SHORT).show()
                }
            }
            colorRow.addView(chip, LinearLayout.LayoutParams(0, dp(40), 1f).apply {
                marginEnd = dp(5)
            })
        }
        card.addView(colorRow)

        card.addView(label("Размер островка"))
        card.addView(settingSeekBar(
            max = 30,
            current = prefs.getInt("island_size", 12),
            summary = { "Масштаб: ${it + 85}%" },
            key = "island_size"
        ))

        card.addView(label("Положение по высоте"))
        card.addView(settingSeekBar(
            max = 30,
            current = prefs.getInt("island_offset", 3).coerceIn(0, 30),
            summary = { "Отступ сверху: ${it} dp" },
            key = "island_offset"
        ))

        card.addView(Switch(this).apply {
            text = "Показывать второй круг для второго приложения"
            textSize = 13f
            setTextColor(textColor)
            isChecked = prefs.getBoolean("show_second", true)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("show_second", checked).apply()
            }
        })
        card.addView(TextView(this).apply {
            text = "Настройки применяются к следующим уведомлениям."
            textSize = 11f
            setTextColor(secondaryColor)
            setPadding(0, dp(8), 0, 0)
        })
        return card
    }

    private fun settingSeekBar(
        max: Int,
        current: Int,
        summary: (Int) -> String,
        key: String
    ): View {
        val wrapper = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val valueText = TextView(this).apply {
            text = summary(current)
            textSize = 12f
            setTextColor(secondaryColor)
        }
        wrapper.addView(valueText)
        wrapper.addView(SeekBar(this).apply {
            this.max = max
            progress = current.coerceIn(0, max)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                    valueText.text = summary(value)
                    if (fromUser) prefs.edit().putInt(key, value).apply()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        })
        return wrapper
    }

    private fun label(value: String) = TextView(this).apply {
        text = value
        textSize = 13f
        setTextColor(textColor)
        setPadding(0, dp(12), 0, dp(3))
    }

    private fun sectionTitle(value: String) = TextView(this).apply {
        text = value
        textSize = 11f
        letterSpacing = 0.08f
        setTextColor(secondaryColor)
        setPadding(0, 0, 0, dp(6))
    }

    private fun colorFor(value: String): Int = when (value) {
        "graphite" -> Color.rgb(48, 48, 52)
        "purple" -> Color.rgb(76, 45, 112)
        "blue" -> Color.rgb(25, 65, 120)
        else -> Color.BLACK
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
            val icon = ImageView(this).apply {
                setImageDrawable(packageManager.getApplicationIcon(app))
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = "Иконка приложения"
            }
            row.addView(icon, LinearLayout.LayoutParams(dp(42), dp(42)))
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
                }
            })
            appList.addView(row)
            if (index != filtered.lastIndex) {
                appList.addView(View(this).apply { setBackgroundColor(Color.rgb(65, 65, 65)) },
                    LinearLayout.LayoutParams(-1, dp(1)).apply {
                        topMargin = dp(2)
                        bottomMargin = dp(2)
                    })
            }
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
