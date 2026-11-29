package com.fixpipe.nmeabroadcaster

import android.content.Context
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import com.hoho.android.usbserial.driver.UsbSerialProber
import com.hoho.android.usbserial.driver.UsbSerialPort
import java.util.concurrent.Executors
import java.util.concurrent.Future

class UsbNmeaReader(
    context: Context,
    private val device: UsbDevice,
    val baudRate: Int = 9600,
    private val onSentence: (String) -> Unit,
    private val onDisconnect: () -> Unit
) {
    private val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
    private val executor = Executors.newSingleThreadExecutor()
    private var future: Future<*>? = null
    @Volatile private var running = false

    fun start() {
        running = true
        future = executor.submit {
            try {
                val drivers = UsbSerialProber.getDefaultProber().findAllDrivers(usbManager)
                val driver = drivers.firstOrNull { it.device.deviceId == device.deviceId }
                    ?: return@submit onDisconnect()
                val connection = usbManager.openDevice(driver.device)
                    ?: return@submit onDisconnect()
                val port = driver.ports[0]
                port.open(connection)
                port.setParameters(baudRate, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
                port.dtr = true

                val buf = ByteArray(1024)
                val lineBuilder = StringBuilder()
                while (running) {
                    val n = try { port.read(buf, 500) } catch (_: Exception) { break }
                    if (n > 0) {
                        val chunk = String(buf, 0, n, Charsets.US_ASCII)
                        for (ch in chunk) {
                            if (ch == '\n') {
                                val line = lineBuilder.toString().trim()
                                if (line.startsWith("\$") && line.length > 6) onSentence(line)
                                lineBuilder.clear()
                            } else if (ch != '\r') {
                                lineBuilder.append(ch)
                            }
                        }
                    }
                }
                try { port.close() } catch (_: Exception) {}
            } catch (_: Exception) {}
            if (running) onDisconnect()
        }
    }

    fun stop() {
        running = false
        future?.cancel(true)
        executor.shutdown()
    }
}
