package com.fixpipe.nmeabroadcaster

import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.util.UUID

class ConsumersActivity : AppCompatActivity() {

    private lateinit var listLayout: LinearLayout
    private lateinit var consumers: MutableList<Consumer>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
        }

        root.addView(TextView(this).apply {
            text = "Получатели"
            textSize = 20f
            setPadding(0, 0, 0, 32)
        })

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        listLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(listLayout)
        root.addView(scroll)

        root.addView(Button(this).apply {
            text = "+ Добавить получателя"
            setOnClickListener { showEditDialog(null) }
        })

        setContentView(root)

        consumers = ConsumerStore.load(this)
        renderList()
    }

    override fun onPause() {
        super.onPause()
        ConsumerStore.save(this, consumers)
        NmeaHub.refresh(this)
    }

    private fun renderList() {
        listLayout.removeAllViews()
        for (consumer in consumers) {
            listLayout.addView(buildRow(consumer))
        }
    }

    private fun buildRow(consumer: Consumer): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 24, 0, 24)
        }

        row.addView(Switch(this).apply {
            isChecked = consumer.enabled
            setOnCheckedChangeListener { _, checked ->
                consumer.enabled = checked
                ConsumerStore.save(this@ConsumersActivity, consumers)
                NmeaHub.refresh(this@ConsumersActivity)
            }
        })

        row.addView(TextView(this).apply {
            text = if (consumer.listen) {
                "${consumer.name}\nслушает порт ${consumer.port} (сервер)"
            } else {
                "${consumer.name}\n${consumer.ip}:${consumer.port} ${if (consumer.tcp) "TCP" else "UDP"}"
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(24, 0, 24, 0)
        })

        row.addView(Button(this).apply {
            text = "✎"
            setOnClickListener { showEditDialog(consumer) }
        })

        row.addView(Button(this).apply {
            text = "✕"
            setOnClickListener {
                consumers.remove(consumer)
                ConsumerStore.save(this@ConsumersActivity, consumers)
                NmeaHub.refresh(this@ConsumersActivity)
                renderList()
            }
        })

        return row
    }

    private fun showEditDialog(existing: Consumer?) {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(64, 32, 64, 0)
        }

        val nameInput = EditText(this).apply { hint = "Название"; setText(existing?.name ?: "") }
        val ipInput = EditText(this).apply { hint = "IP адрес"; setText(existing?.ip ?: "") }
        val portInput = EditText(this).apply {
            hint = "Порт"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText((existing?.port ?: 10110).toString())
        }

        val protocolGroup = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val udpRadio = RadioButton(this).apply { text = "UDP" }
        val tcpRadio = RadioButton(this).apply { text = "TCP" }
        protocolGroup.addView(udpRadio)
        protocolGroup.addView(tcpRadio)
        if (existing?.tcp == true) tcpRadio.isChecked = true else udpRadio.isChecked = true

        val listenCheck = CheckBox(this).apply {
            text = "Слушать порт (режим сервера) — для раздачи интернета с телефона"
            isChecked = existing?.listen ?: false
        }
        val updateIpEnabled = {
            ipInput.isEnabled = !(tcpRadio.isChecked && listenCheck.isChecked)
        }
        tcpRadio.setOnClickListener { updateIpEnabled() }
        udpRadio.setOnClickListener { listenCheck.isChecked = false; updateIpEnabled() }
        listenCheck.setOnCheckedChangeListener { _, _ -> updateIpEnabled() }
        updateIpEnabled()

        layout.addView(nameInput)
        layout.addView(ipInput)
        layout.addView(portInput)
        layout.addView(protocolGroup)
        layout.addView(listenCheck)

        AlertDialog.Builder(this)
            .setTitle(if (existing == null) "Новый получатель" else "Изменить получателя")
            .setView(layout)
            .setPositiveButton("Сохранить") { _, _ ->
                val name = nameInput.text.toString().trim().ifEmpty { "Без имени" }
                val ip = ipInput.text.toString().trim()
                val port = portInput.text.toString().trim().toIntOrNull() ?: 10110
                val tcp = tcpRadio.isChecked
                val listen = tcp && listenCheck.isChecked
                if (existing != null) {
                    existing.name = name
                    existing.ip = ip
                    existing.port = port
                    existing.tcp = tcp
                    existing.listen = listen
                } else {
                    consumers.add(Consumer(UUID.randomUUID().toString(), name, ip, port, tcp, enabled = false, listen = listen))
                }
                ConsumerStore.save(this, consumers)
                NmeaHub.refresh(this)
                renderList()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }
}
