package com.fixpipe.nmeabroadcaster

import android.animation.ObjectAnimator
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

class SettingsActivity : AppCompatActivity() {
    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
    private val prefs by lazy { getSharedPreferences("settings", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bg = getColor(R.color.bg)
        val surface = getColor(R.color.surface)
        val border = getColor(R.color.divider)
        val accent = getColor(R.color.accent)
        val primary = getColor(R.color.text_primary)
        val secondary = getColor(R.color.text_secondary)

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg) }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(24), dp(10), dp(24), dp(14)); setBackgroundColor(surface) }
        header.addView(TextView(this).apply {
            text = "←"; textSize = 24f; setTextColor(accent); gravity = Gravity.CENTER; contentDescription = getString(R.string.settings)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)); setOnClickListener { finish() }
        })
        header.addView(TextView(this).apply { text = getString(R.string.settings); textSize = 17f; typeface = android.graphics.Typeface.DEFAULT_BOLD; setTextColor(primary); layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) })
        root.addView(header)
        root.addView(View(this).apply { setBackgroundColor(border); layoutParams = LinearLayout.LayoutParams(-1, dp(1)) })

        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(24), dp(24), dp(24)) }
        content.addView(sectionTitle(getString(R.string.settings_language), secondary))
        content.addView(settingRow(getString(R.string.settings_language), languageLabel(), primary, secondary) { chooseLanguage() })
        content.addView(spacer(18))
        content.addView(sectionTitle(getString(R.string.settings_palette), secondary))
        content.addView(settingRow(getString(R.string.settings_palette), if (prefs.getBoolean("light_theme", false)) getString(R.string.settings_light) else getString(R.string.settings_dark), primary, secondary) { chooseTheme() })
        content.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(-1, 0, 1f) })

        val signature = TextView(this).apply {
            text = "🐈  ${getString(R.string.authored_by)}  ♫"
            textSize = 14f; gravity = Gravity.CENTER; setTextColor(Color.parseColor("#272925")); setPadding(dp(16), dp(15), dp(16), dp(15))
            background = rounded(Color.parseColor("#EAE7DF"), Color.parseColor("#272925"), 18)
            contentDescription = "${getString(R.string.authored_by)} — GitHub"
            setOnClickListener { animateSignature(this) }
        }
        content.addView(signature, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))
        root.addView(ScrollView(this).apply { addView(content); layoutParams = LinearLayout.LayoutParams(-1, 0, 1f) })
        setContentView(root)
        signature.post { wakeSignature(signature) }
    }

    private fun sectionTitle(text: String, color: Int) = TextView(this).apply { this.text = text.uppercase(); textSize = 11f; letterSpacing = .1f; setTextColor(color); setPadding(0, 0, 0, dp(8)) }
    private fun spacer(height: Int) = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(height)) }
    private fun rounded(fill: Int, stroke: Int, radius: Int) = android.graphics.drawable.GradientDrawable().apply { setColor(fill); setStroke(dp(1), stroke); cornerRadius = dp(radius).toFloat() }

    private fun settingRow(label: String, value: String, primary: Int, secondary: Int, onClick: () -> Unit) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(16), dp(14), dp(16)); background = rounded(getColor(R.color.surface2), getColor(R.color.divider), 13); isClickable = true; isFocusable = true; contentDescription = "$label: $value"; setOnClickListener { onClick() }
        addView(LinearLayout(this@SettingsActivity).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f); addView(TextView(this@SettingsActivity).apply { text = label; textSize = 15f; setTextColor(primary) }); addView(TextView(this@SettingsActivity).apply { text = value; textSize = 12f; setTextColor(secondary); setPadding(0, dp(4), 0, 0) }) })
        addView(TextView(this@SettingsActivity).apply { text = "›"; textSize = 28f; setTextColor(getColor(R.color.accent)) })
    }

    private fun languageLabel() = if (AppCompatDelegate.getApplicationLocales().toLanguageTags().startsWith("ru")) getString(R.string.settings_language_russian) else getString(R.string.settings_language_english)
    private fun chooseLanguage() {
        AlertDialog.Builder(this, R.style.Theme_Nmea2ip_Dialog).setSingleChoiceItems(arrayOf(getString(R.string.settings_language_english), getString(R.string.settings_language_russian)), if (languageLabel() == getString(R.string.settings_language_russian)) 1 else 0) { dialog, choice ->
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(if (choice == 0) "en" else "ru")); dialog.dismiss(); recreate()
        }.show()
    }
    private fun chooseTheme() {
        AlertDialog.Builder(this, R.style.Theme_Nmea2ip_Dialog).setSingleChoiceItems(arrayOf(getString(R.string.settings_dark), getString(R.string.settings_light)), if (prefs.getBoolean("light_theme", false)) 1 else 0) { dialog, choice ->
            prefs.edit().putBoolean("light_theme", choice == 1).apply(); AppCompatDelegate.setDefaultNightMode(if (choice == 1) AppCompatDelegate.MODE_NIGHT_NO else AppCompatDelegate.MODE_NIGHT_YES); dialog.dismiss()
        }.show()
    }
    private fun wakeSignature(view: View) { if (android.animation.ValueAnimator.areAnimatorsEnabled()) ObjectAnimator.ofFloat(view, View.ALPHA, .6f, 1f).apply { duration = 700; start() } }
    private fun animateSignature(view: View) {
        if (android.animation.ValueAnimator.areAnimatorsEnabled()) ObjectAnimator.ofFloat(view, View.ROTATION, 0f, -3f, 3f, -3f, 0f).apply { duration = 720; start() }
        view.postDelayed({ startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/murpiano"))) }, 2000)
    }
}
