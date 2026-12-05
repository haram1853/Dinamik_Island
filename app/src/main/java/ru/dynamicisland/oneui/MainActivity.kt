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
    private lateinit var apps: LinearLayout
    private lateinit var search: EditText
    private var installed: List<ApplicationInfo> = emptyList()
    private val bg = Color.rgb(8, 8, 10)
    private val card = Color.rgb(27, 27, 30)
    private val white = Color.WHITE
    private val secondary = Color.rgb(160, 160, 166)
    private val blue = Color.rgb(10, 132, 255)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            setBackgroundColor(bg)
        }
        root.addView(TextView(this).apply {
            text = "Dynamic Island"
            textSize = 29f
            setTextColor(white)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        })
        root.addView(TextView(this).apply {
            text = "Настройка островка"
            textSize = 14f
            setTextColor(secondary)
            setPadding(0, dp(4), 0, dp(18))
        })

        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(previewCard())
        content.addView(settingsCard(), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })

        val access = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(14), 0, dp(4))
        }
        access.addView(action("Доступ к уведомлениям") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        access.addView(action("Поверх окон") {
            if (Settings.canDrawOverlays(this)) Toast.makeText(this, "Разрешение уже включено", Toast.LENGTH_SHORT).show()
            else startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(8) })
        content.addView(access)

        search = EditText(this).apply {
            hint = "Поиск приложений"
            setSingleLine(true)
            textSize = 15f
            setTextColor(white)
            setHintTextColor(secondary)
            setPadding(dp(14), 0, dp(14), 0)
            background = shape(card, 14)
            addTextChangedListener(SimpleTextWatcher { renderApps(it) })
        }
        content.addView(search, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(12); bottomMargin = dp(10) })
        content.addView(label("ВЫБОР ПРИЛОЖЕНИЙ ДЛЯ ОСТРОВКА"))
        content.addView(TextView(this).apply { text = "Выбери от 1 до 3 приложений: первое будет основной капсулой, остальные появятся отдельными кругами по бокам."; textSize = 11f; setTextColor(secondary); setPadding(0, 0, 0, dp(9)) })
        apps = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(card, 18)
            setPadding(dp(12), dp(4), dp(12), dp(4))
        }
        content.addView(apps)
        val scroll = ScrollView(this).apply { addView(content); isFillViewport = true }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        loadApps()
    }

    private fun previewCard(): View {
        val box = panel()
        box.addView(label("ПРЕДПРОСМОТР"))
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(18), 0, dp(18))
        }
        val island = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = shape(Color.BLACK, 40)
            setPadding(dp(18), dp(10), dp(18), dp(10))
            elevation = dp(8).toFloat()
        }
        island.addView(View(this).apply {
            background = shape(Color.rgb(38, 38, 40), 30)
        }, LinearLayout.LayoutParams(dp(9), dp(9)))
        island.addView(TextView(this).apply {
            text = "  Dynamic Island"
            textSize = 13f
            setTextColor(white)
            typeface = Typeface.DEFAULT_BOLD
        })
        island.addView(View(this).apply {
            background = shape(Color.rgb(48, 48, 52), 30)
        }, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginStart = dp(12) })
        row.addView(island)
        box.addView(row)
        box.addView(TextView(this).apply {
            text = "Компактный вид превращается в расширенный при уведомлениях и воспроизведении."
            textSize = 12f
            setTextColor(secondary)
        })
        return box
    }

    private fun settingsCard(): View {
        val box = panel()
        box.addView(label("ПОВЕДЕНИЕ"))
        box.addView(settingName("Показывать островок"))
        box.addView(choices(listOf("По событиям" to "events", "Всегда" to "always", "Только медиа" to "media"), "display_mode", "events"))
        box.addView(settingName("Лимит уведомлений без выбранных приложений"))
        box.addView(choices(listOf("1" to "1", "2" to "2", "3" to "3"), "max_apps", "2", true))
        box.addView(toggle("Показывать уведомления о звонках", false, "show_calls"))
        box.addView(toggle("Плавные анимации", true, "animations"))
        box.addView(label("ВНЕШНИЙ ВИД"))
        box.addView(settingName("Цвет островка"))
        box.addView(choices(listOf("Чёрный" to "black", "Графит" to "graphite", "Синий" to "blue"), "island_color", "black"))
        box.addView(settingName("Прозрачность"))
        box.addView(slider("island_opacity", 100, 30, 100, "%"))
        box.addView(settingName("Размер"))
        box.addView(slider("island_size", 100, 80, 120, "%"))
        box.addView(settingName("Положение"))
        box.addView(TextView(this).apply {
            text = "Закреплено по центру фронтальной камеры"
            textSize = 12f
            setTextColor(secondary)
            setPadding(0, dp(4), 0, dp(8))
        })
        box.addView(settingName("Скругление"))
        box.addView(choices(listOf("Мягкое" to "soft", "Обычное" to "normal", "Максимальное" to "round"), "corner_style", "round"))
        return box
    }

    private fun panel() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = shape(card, 20)
        setPadding(dp(16), dp(15), dp(16), dp(16))
    }

    private fun choices(items: List<Pair<String, String>>, key: String, default: String, numeric: Boolean = false): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val selected = if (numeric) prefs.getInt(key, default.toInt()).toString() else prefs.getString(key, default)
        items.forEachIndexed { index, item ->
            val active = item.second == selected
            row.addView(TextView(this).apply {
                text = item.first
                textSize = 11f
                gravity = Gravity.CENTER
                setTextColor(if (active) white else secondary)
                background = shape(if (active) blue else Color.rgb(43, 43, 47), 12)
                setPadding(dp(4), dp(11), dp(4), dp(11))
                setOnClickListener {
                    val edit = prefs.edit()
                    if (numeric) edit.putInt(key, item.second.toInt()) else edit.putString(key, item.second)
                    edit.apply()
                    notifyService()
                    recreate()
                }
            }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { if (index > 0) marginStart = dp(5) })
        }
        return row
    }

    private fun slider(key: String, default: Int, min: Int, max: Int, suffix: String): View {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val current = prefs.getInt(key, default).coerceIn(min, max)
        val value = TextView(this).apply { text = "$current$suffix"; textSize = 12f; setTextColor(secondary) }
        wrap.addView(value)
        wrap.addView(SeekBar(this).apply {
            this.max = max - min
            progress = current - min
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val actual = progress + min
                    value.text = "$actual$suffix"
                    if (fromUser) {
                        prefs.edit().putInt(key, actual).apply()
                        notifyService()
                    }
                }
                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar?) {}
            })
        })
        return wrap
    }

    private fun toggle(title: String, default: Boolean, key: String) = Switch(this).apply {
        text = title
        textSize = 13f
        setTextColor(white)
        isChecked = prefs.getBoolean(key, default)
        setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean(key, checked).apply(); notifyService() }
        setPadding(0, dp(8), 0, dp(8))
    }

    private fun settingName(value: String) = TextView(this).apply {
        text = value
        textSize = 13f
        setTextColor(white)
        setPadding(0, dp(13), 0, dp(5))
    }

    private fun label(value: String) = TextView(this).apply {
        text = value
        textSize = 10f
        letterSpacing = .08f
        setTextColor(secondary)
        setPadding(0, dp(4), 0, dp(9))
        typeface = Typeface.DEFAULT_BOLD
    }

    private fun action(textValue: String, click: () -> Unit) = TextView(this).apply {
        text = textValue
        gravity = Gravity.CENTER
        textSize = 12f
        setTextColor(white)
        background = shape(Color.rgb(43, 43, 47), 14)
        setOnClickListener { click() }
    }

    private fun notifyService() {
        sendBroadcast(Intent("ru.dynamicisland.oneui.SETTINGS_CHANGED").setPackage(packageName))
    }

    override fun onResume() {
        super.onResume()
        if (::apps.isInitialized) renderApps(search.text.toString())
    }

    private fun loadApps() {
        installed = packageManager.getInstalledApplications(0)
            .filter { it.packageName != packageName && packageManager.getLaunchIntentForPackage(it.packageName) != null }
            .sortedBy { packageManager.getApplicationLabel(it).toString().lowercase() }
        renderApps("")
    }

    private fun renderApps(query: String) {
        if (!::apps.isInitialized) return
        apps.removeAllViews()
        val filtered = installed.filter { packageManager.getApplicationLabel(it).toString().contains(query, true) }
        if (filtered.isEmpty()) {
            apps.addView(TextView(this).apply { text = "Ничего не найдено"; setTextColor(secondary); setPadding(dp(12), dp(18), dp(12), dp(18)) })
            return
        }
        filtered.forEachIndexed { index, app ->
            val name = packageManager.getApplicationLabel(app).toString()
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(5), dp(8), dp(3), dp(8)) }
            row.addView(ImageView(this).apply { setImageDrawable(packageManager.getApplicationIcon(app)) }, LinearLayout.LayoutParams(dp(38), dp(38)))
            row.addView(TextView(this).apply { text = name; textSize = 13f; setTextColor(white); setPadding(dp(10), 0, dp(4), 0); maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f))
            val switches = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
            switches.addView(Switch(this).apply {
                text = "В островке"
                textSize = 9f
                isChecked = selectedIslandApps().contains(app.packageName)
                setOnCheckedChangeListener { _, checked ->
                    val chosen = selectedIslandApps().toMutableList()
                    if (checked && !chosen.contains(app.packageName)) {
                        if (chosen.size >= 3) {
                            Toast.makeText(this@MainActivity, "Можно выбрать не больше 3 приложений", Toast.LENGTH_SHORT).show()
                            isChecked = false
                            return@setOnCheckedChangeListener
                        }
                        chosen.add(app.packageName)
                    } else if (!checked) chosen.remove(app.packageName)
                    prefs.edit().putString("selected_apps", chosen.joinToString("|")).apply()
                    notifyService()
                }
            })
            switches.addView(Switch(this).apply {
                text = "Уведомления"
                textSize = 9f
                isChecked = prefs.getBoolean(app.packageName, true)
                setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean(app.packageName, checked).apply(); notifyService() }
            })
            row.addView(switches)
            apps.addView(row)
            if (index != filtered.lastIndex) apps.addView(View(this).apply { setBackgroundColor(Color.rgb(57, 57, 60)) }, LinearLayout.LayoutParams(-1, dp(1)))
        }
    }

    private fun selectedIslandApps(): List<String> = prefs.getString("selected_apps", "").orEmpty().split("|").filter { it.isNotBlank() }.take(3)

    private fun shape(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}

private class SimpleTextWatcher(private val callback: (String) -> Unit) : android.text.TextWatcher {
    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { callback(s?.toString().orEmpty()) }
    override fun afterTextChanged(s: android.text.Editable?) {}
}
