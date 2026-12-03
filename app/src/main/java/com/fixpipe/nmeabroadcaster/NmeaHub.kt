package com.fixpipe.nmeabroadcaster

import android.content.Context
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

object NmeaHub {

    private class Link(val consumer: Consumer) {
        val io: ExecutorService = Executors.newSingleThreadExecutor()
        private var udp: DatagramSocket? = null
        private var tcp: Socket? = null
        private var tcpOut: OutputStream? = null

        private var serverSocket: ServerSocket? = null
        private val listenClients = CopyOnWriteArrayList<Socket>()
        private var acceptThread: Thread? = null

        init {
            if (consumer.tcp && consumer.listen) {
                acceptThread = Thread {
                    try {
                        val server = ServerSocket(consumer.port)
                        serverSocket = server
                        while (true) {
                            val client = server.accept()
                            listenClients.add(client)
                        }
                    } catch (_: Exception) {
                        // socket closed or bind failed, thread exits
                    }
                }.apply { isDaemon = true; start() }
            }
        }

        fun send(line: String) {
            io.execute {
                try {
                    if (consumer.tcp && consumer.listen) {
                        val data = line.toByteArray()
                        val dead = mutableListOf<Socket>()
                        for (c in listenClients) {
                            try {
                                c.getOutputStream().write(data)
                                c.getOutputStream().flush()
                            } catch (e: Exception) {
                                dead.add(c)
                            }
                        }
                        listenClients.removeAll(dead)
                        dead.forEach { try { it.close() } catch (_: Exception) {} }
                    } else if (consumer.tcp) {
                        if (tcp == null || tcp?.isClosed != false || tcp?.isConnected != true) {
                            closeClientSocket()
                            tcp = Socket(consumer.ip, consumer.port)
                            tcpOut = tcp!!.getOutputStream()
                        }
                        tcpOut?.write(line.toByteArray())
                        tcpOut?.flush()
                    } else {
                        if (udp == null) udp = DatagramSocket()
                        val data = line.toByteArray()
                        udp!!.send(DatagramPacket(data, data.size, InetAddress.getByName(consumer.ip), consumer.port))
                    }
                } catch (e: Exception) {
                    closeClientSocket()
                }
            }
        }

        private fun closeClientSocket() {
            try { tcpOut?.close() } catch (_: Exception) {}
            try { tcp?.close() } catch (_: Exception) {}
            tcpOut = null
            tcp = null
        }

        fun shutdown() {
            io.execute {
                closeClientSocket()
                try { udp?.close() } catch (_: Exception) {}
            }
            io.shutdown()
            try { serverSocket?.close() } catch (_: Exception) {}
            acceptThread?.interrupt()
            for (c in listenClients) try { c.close() } catch (_: Exception) {}
            listenClients.clear()
        }
    }

    private val links = mutableMapOf<String, Link>()

    var onRefresh: (() -> Unit)? = null

    @Synchronized
    fun refresh(context: Context) {
        val consumers = ConsumerStore.load(context)
        val enabled = consumers.filter { it.enabled }
        val enabledIds = enabled.map { it.id }.toSet()

        for (id in links.keys - enabledIds) {
            links.remove(id)?.shutdown()
        }

        for (c in enabled) {
            val existing = links[c.id]
            if (existing == null || existing.consumer != c) {
                existing?.shutdown()
                links[c.id] = Link(c)
            }
        }
        onRefresh?.invoke()
    }

    @Synchronized
    fun activeConsumerCount(context: Context): Int =
        ConsumerStore.load(context).count { it.enabled }

    @Synchronized
    fun onNmea(sentence: String) {
        val line = sentence + "\r\n"
        for (link in links.values) link.send(line)
    }
}
