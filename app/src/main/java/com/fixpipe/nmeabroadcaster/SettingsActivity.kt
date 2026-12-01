package com.fixpipe.nmeabroadcaster

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

class SettingsActivity : AppCompatActivity() {
    private fun dp(v: Int) = (v * resources.displayMetrics.density + .5f).toInt()
    private val prefs by lazy { getSharedPreferences("settings", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bg       = getColor(R.color.bg)
        val surface  = getColor(R.color.surface)
        val border   = getColor(R.color.divider)
        val accent   = getColor(R.color.accent)
        val primary  = getColor(R.color.text_primary)
        val secondary = getColor(R.color.text_secondary)
        val surface2 = getColor(R.color.surface2)
        val bgText   = getColor(R.color.bg)

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg) }

        // Header: title + × close
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(24), dp(10), dp(16), dp(14))
            setBackgroundColor(surface)
        }
        header.addView(TextView(this).apply {
            text = getString(R.string.settings)
            textSize = 17f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(primary)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(TextView(this).apply {
            text = "✕"; textSize = 20f; gravity = Gravity.CENTER; setTextColor(secondary)
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            setOnClickListener { finish() }
        })
        root.addView(header)
        root.addView(View(this).apply { setBackgroundColor(border); layoutParams = LinearLayout.LayoutParams(-1, dp(1)) })

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }

        val isRu    = AppCompatDelegate.getApplicationLocales().toLanguageTags().startsWith("ru")
        val isLight = prefs.getBoolean("light_theme", false)

        // Language + Theme in one row (side by side)
        val controlsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        // Language group
        val langGroup = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        langGroup.addView(label(getString(R.string.settings_language), secondary))
        langGroup.addView(spacer(6))
        langGroup.addView(toggle(
            listOf(getString(R.string.settings_language_russian), getString(R.string.settings_language_english)),
            if (isRu) 0 else 1,
            accent, bgText, secondary, surface2, border
        ) { choice ->
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(if (choice == 0) "ru" else "en"))
            recreate()
        })
        controlsRow.addView(langGroup, LinearLayout.LayoutParams(0, -2, 1f))

        controlsRow.addView(spacer(16).apply { layoutParams = LinearLayout.LayoutParams(dp(16), 1) })

        // Theme group
        val themeGroup = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END }
        themeGroup.addView(label(getString(R.string.settings_palette), secondary).apply {
            gravity = Gravity.END
        })
        themeGroup.addView(spacer(6))
        themeGroup.addView(toggle(
            listOf(getString(R.string.settings_dark), getString(R.string.settings_light)),
            if (isLight) 1 else 0,
            accent, bgText, secondary, surface2, border
        ) { choice ->
            prefs.edit().putBoolean("light_theme", choice == 1).apply()
            AppCompatDelegate.setDefaultNightMode(
                if (choice == 1) AppCompatDelegate.MODE_NIGHT_NO else AppCompatDelegate.MODE_NIGHT_YES
            )
        })
        controlsRow.addView(themeGroup, LinearLayout.LayoutParams(0, -2, 1f))

        content.addView(controlsRow)
        content.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(-1, 0, 1f) })

        // Authorship — 90% of window width, centered
        val signature = WebView(this).apply {
            settings.javaScriptEnabled = true
            setBackgroundColor(0x00000000)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val url = request?.url?.toString() ?: return false
                    if (url.startsWith("https://github.com")) {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        return true
                    }
                    return false
                }
            }
            loadUrl("file:///android_asset/murpiano_signature.html")
        }
        val sigOuter = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(8))
        }
        sigOuter.addView(Space(this), LinearLayout.LayoutParams(0, 1, 0.5f))
        sigOuter.addView(signature, LinearLayout.LayoutParams(0, dp(72), 9f))
        sigOuter.addView(Space(this), LinearLayout.LayoutParams(0, 1, 0.5f))
        content.addView(sigOuter)

        root.addView(ScrollView(this).apply { addView(content); layoutParams = LinearLayout.LayoutParams(-1, 0, 1f) })
        setContentView(root)
    }

    private fun label(text: String, color: Int) = TextView(this).apply {
        this.text = text.uppercase(); textSize = 11f; letterSpacing = .1f; setTextColor(color)
    }

    private fun spacer(h: Int) = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(h)) }

    private fun rounded(fill: Int, stroke: Int, radius: Int) =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(fill); setStroke(dp(1), stroke); cornerRadius = dp(radius).toFloat()
        }

    private fun toggle(
        options: List<String>,
        selectedIndex: Int,
        accent: Int, bgText: Int, secondary: Int, surface2: Int, border: Int,
        onSelect: (Int) -> Unit
    ): LinearLayout {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(surface2, border, 10)
            setPadding(dp(3), dp(3), dp(3), dp(3))
        }
        val buttons = mutableListOf<TextView>()
        options.forEachIndexed { index, label ->
            val btn = TextView(this).apply {
                text = label; textSize = 13f; gravity = Gravity.CENTER
                setPadding(dp(14), dp(7), dp(14), dp(7))
                isClickable = true; isFocusable = true
            }
            btn.background = if (index == selectedIndex) rounded(accent, accent, 8) else null
            btn.setTextColor(if (index == selectedIndex) bgText else secondary)
            btn.setOnClickListener {
                buttons.forEachIndexed { i, b ->
                    b.background = if (i == index) rounded(accent, accent, 8) else null
                    b.setTextColor(if (i == index) bgText else secondary)
                }
                onSelect(index)
            }
            buttons.add(btn)
            container.addView(btn)
        }
        return container
    }
}
