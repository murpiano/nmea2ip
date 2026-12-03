package com.fixpipe.nmeabroadcaster

import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import java.util.UUID

class ConsumersActivity : AppCompatActivity() {

    private lateinit var listLayout: LinearLayout
    private lateinit var consumers: MutableList<Consumer>

    private val BG get() = getColor(R.color.bg)
    private val SURFACE get() = getColor(R.color.surface)
    private val SURFACE2 get() = getColor(R.color.surface2)
    private val BORDER get() = getColor(R.color.divider)
    private val ACCENT get() = getColor(R.color.accent)
    private val TEXT get() = getColor(R.color.text_primary)
    private val TEXT2 get() = getColor(R.color.text_secondary)
    private val MUTED get() = getColor(R.color.text_muted)
    private val DANGER   = Color.parseColor("#F87171")
    private val OK       = Color.parseColor("#34D399")

    private fun dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT)
        }

        // Header: back + title + add button
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(24), dp(10), dp(24), dp(14))
            setBackgroundColor(SURFACE)
        }
        val backBtn = TextView(this).apply {
            text = "←"
            textSize = 22f
            setTextColor(ACCENT)
            setPadding(dp(4), dp(2), dp(16), dp(2))
            setOnClickListener { finish() }
        }
        val titleTv = TextView(this).apply {
            text = getString(R.string.receivers_title)
            textSize = 17f
            setTextColor(TEXT)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleTv.setTypeface(null, android.graphics.Typeface.BOLD)
        val addBtn = TextView(this).apply {
            text = getString(R.string.add_button)
            textSize = 13f
            setTextColor(BG)
            setTypeface(null, android.graphics.Typeface.BOLD)
            setBackgroundColor(ACCENT)
            setPadding(dp(14), dp(7), dp(14), dp(7))
            background = roundedBg(ACCENT, 20f)
            setOnClickListener { showEditDialog(null) }
        }
        header.addView(backBtn)
        header.addView(titleTv)
        header.addView(addBtn)
        root.addView(header)

        // Bottom border on header
        val divider = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
            setBackgroundColor(BORDER)
        }
        root.addView(divider)

        // Scrollable list
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        listLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(20), dp(24), dp(28))
        }
        scroll.addView(listLayout)
        root.addView(scroll)

        setContentView(root)
        consumers = ConsumerStore.load(this)
        renderList()
    }

    override fun onPause() {
        super.onPause()
        ConsumerStore.save(this, consumers)
        NmeaHub.refresh(this)
    }

    private fun roundedBg(color: Int, radiusDp: Float): android.graphics.drawable.GradientDrawable {
        return android.graphics.drawable.GradientDrawable().also {
            it.setColor(color)
            it.cornerRadius = radiusDp * resources.displayMetrics.density
        }
    }

    private fun borderedRoundedBg(fillColor: Int, strokeColor: Int, radiusDp: Float): android.graphics.drawable.GradientDrawable {
        return android.graphics.drawable.GradientDrawable().also {
            it.setColor(fillColor)
            it.setStroke(dp(1), strokeColor)
            it.cornerRadius = radiusDp * resources.displayMetrics.density
        }
    }

    private fun renderList() {
        listLayout.removeAllViews()
        if (consumers.isEmpty()) {
            listLayout.addView(TextView(this).apply {
                text = getString(R.string.no_receivers)
                textSize = 14f
                setTextColor(MUTED)
                gravity = Gravity.CENTER
                setPadding(0, dp(40), 0, dp(40))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            })
        }
        for ((idx, consumer) in consumers.withIndex()) {
            listLayout.addView(buildCard(consumer))
            if (idx < consumers.size - 1) {
                listLayout.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(10))
                })
            }
        }
    }

    private fun buildCard(consumer: Consumer): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = borderedRoundedBg(
                SURFACE,
                if (consumer.enabled) Color.argb(56, 34, 211, 238) else BORDER,
                13f
            )
        }

        // Toggle switch
        val toggle = SwitchCompat(this).apply {
            isChecked = consumer.enabled
            thumbTintList = android.content.res.ColorStateList.valueOf(if (consumer.enabled) ACCENT else TEXT2)
            trackTintList = android.content.res.ColorStateList.valueOf(if (consumer.enabled) Color.argb(80, 34, 211, 238) else SURFACE2)
            setOnCheckedChangeListener { _, checked ->
                consumer.enabled = checked
                thumbTintList = android.content.res.ColorStateList.valueOf(if (checked) ACCENT else TEXT2)
                trackTintList = android.content.res.ColorStateList.valueOf(if (checked) Color.argb(80, 34, 211, 238) else SURFACE2)
                card.background = borderedRoundedBg(
                    SURFACE,
                    if (checked) Color.argb(56, 34, 211, 238) else BORDER,
                    13f
                )
                ConsumerStore.save(this@ConsumersActivity, consumers)
                NmeaHub.refresh(this@ConsumersActivity)
            }
        }

        // Info column
        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).also {
                it.marginStart = dp(14); it.marginEnd = dp(10)
            }
        }

        // Name + protocol badge
        val nameRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).also {
                it.bottomMargin = dp(4)
            }
        }
        nameRow.addView(TextView(this).apply {
            text = consumer.name
            textSize = 14f
            setTextColor(TEXT)
            setTypeface(null, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).also {
                it.marginEnd = dp(8)
            }
        })
        val protoLabel = when {
            consumer.listen -> "SERVER"
            consumer.tcp    -> "TCP"
            else            -> "UDP"
        }
        val protoColor = when {
            consumer.listen -> OK
            consumer.tcp    -> Color.parseColor("#A78BFA")
            else            -> ACCENT
        }
        nameRow.addView(TextView(this).apply {
            text = protoLabel
            textSize = 10f
            setTextColor(protoColor)
            setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
            letterSpacing = 0.07f
            setPadding(dp(7), dp(2), dp(7), dp(2))
            background = roundedBg(Color.argb(33, Color.red(protoColor), Color.green(protoColor), Color.blue(protoColor)), 5f)
        })
        info.addView(nameRow)

        val addr = if (consumer.listen) getString(R.string.listening_port_fmt, consumer.port)
                   else getString(R.string.addr_port_fmt, consumer.ip, consumer.port)
        info.addView(TextView(this).apply {
            text = addr
            textSize = 12f
            setTextColor(MUTED)
            typeface = android.graphics.Typeface.MONOSPACE
        })

        // Action buttons
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        actions.addView(iconBtn("✎", TEXT2) {
            showEditDialog(consumer)
        })
        actions.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(5), 1)
        })
        actions.addView(iconBtn("✕", DANGER) {
            consumers.remove(consumer)
            ConsumerStore.save(this, consumers)
            NmeaHub.refresh(this)
            renderList()
        })

        card.addView(toggle)
        card.addView(info)
        card.addView(actions)
        return card
    }

    private fun iconBtn(label: String, tintColor: Int, onClick: () -> Unit): View {
        return TextView(this).apply {
            text = label
            textSize = 14f
            setTextColor(tintColor)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
            background = borderedRoundedBg(SURFACE2, BORDER, 8f)
            setOnClickListener { onClick() }
        }
    }

    private fun showEditDialog(existing: Consumer?) {
        val p = dp(20)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(p, p, p, p)
            setBackgroundColor(SURFACE)
        }

        fun styledEdit(hint: String, text: String = "", numeric: Boolean = false) = EditText(this).apply {
            this.hint = hint
            setText(text)
            if (numeric) inputType = InputType.TYPE_CLASS_NUMBER
            setHintTextColor(MUTED)
            setTextColor(TEXT)
            background = borderedRoundedBg(SURFACE2, BORDER, 8f)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).also {
                it.bottomMargin = dp(12)
            }
        }

        val nameInput = styledEdit(getString(R.string.hint_name), existing?.name ?: "")
        val ipInput   = styledEdit(getString(R.string.hint_ip), existing?.ip ?: "")
        val portInput = styledEdit(getString(R.string.hint_port), (existing?.port ?: 10110).toString(), numeric = true)

        val protoGroup = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).also {
                it.bottomMargin = dp(12)
            }
        }
        fun styledRadio(label: String) = RadioButton(this).apply {
            text = label; setTextColor(TEXT2)
            buttonTintList = android.content.res.ColorStateList.valueOf(ACCENT)
        }
        val udpRadio = styledRadio("UDP")
        val tcpRadio = styledRadio("TCP")
        protoGroup.addView(udpRadio)
        protoGroup.addView(tcpRadio)
        if (existing?.tcp == true) tcpRadio.isChecked = true else udpRadio.isChecked = true

        val listenCheck = androidx.appcompat.widget.SwitchCompat(this).apply {
            text = getString(R.string.listen_mode)
            setTextColor(TEXT2)
            isChecked = existing?.listen ?: false
            thumbTintList = android.content.res.ColorStateList.valueOf(ACCENT)
            trackTintList = android.content.res.ColorStateList.valueOf(Color.argb(80, 34, 211, 238))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).also {
                it.bottomMargin = dp(4)
            }
        }
        val updateIp = { ipInput.isEnabled = !(tcpRadio.isChecked && listenCheck.isChecked) }
        tcpRadio.setOnClickListener { updateIp() }
        udpRadio.setOnClickListener { listenCheck.isChecked = false; updateIp() }
        listenCheck.setOnCheckedChangeListener { _: CompoundButton, _: Boolean -> updateIp() }
        updateIp()

        layout.addView(nameInput)
        layout.addView(ipInput)
        layout.addView(portInput)
        layout.addView(protoGroup)
        layout.addView(listenCheck)

        AlertDialog.Builder(this, R.style.Theme_Nmea2ip_Dialog)
            .setTitle(if (existing == null) getString(R.string.new_receiver) else getString(R.string.edit_receiver))
            .setView(layout)
            .setPositiveButton(getString(R.string.save_button)) { _, _ ->
                val name = nameInput.text.toString().trim().ifEmpty { getString(R.string.unnamed) }
                val ip   = ipInput.text.toString().trim()
                val port = portInput.text.toString().toIntOrNull() ?: 10110
                val tcp  = tcpRadio.isChecked
                val listen = tcp && listenCheck.isChecked
                if (existing != null) {
                    existing.name = name; existing.ip = ip; existing.port = port
                    existing.tcp = tcp; existing.listen = listen
                } else {
                    consumers.add(Consumer(UUID.randomUUID().toString(), name, ip, port, tcp, enabled = false, listen = listen))
                }
                ConsumerStore.save(this, consumers)
                NmeaHub.refresh(this)
                renderList()
            }
            .setNegativeButton(getString(R.string.cancel_button), null)
            .show()
    }
}
