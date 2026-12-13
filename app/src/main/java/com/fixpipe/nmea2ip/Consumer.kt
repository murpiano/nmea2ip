package com.fixpipe.nmea2ip

data class Consumer(
    val id: String,
    var name: String,
    var ip: String,
    var port: Int,
    var tcp: Boolean,
    var enabled: Boolean,
    var listen: Boolean = false
)
