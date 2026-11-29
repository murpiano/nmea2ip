# nmea2ip

Android app that streams NMEA sentences from the phone's GPS over the network. Built with Kotlin and the Android location API.

[![License: MIT](https://img.shields.io/badge/license-MIT-informational)](LICENSE)

[What you can do](#what-you-can-do) · [How it works](#how-it-works) · [Run locally](#run-locally) · [CLI](#cli) · [Rough edges](#rough-edges)

## What you can do

Open the app to see live GPS coordinates, satellite counts per constellation (GPS, GLONASS, BeiDou, Galileo, QZSS), and the last raw NMEA sentence. Add one or more recipients — a UDP target, a TCP server to push to, or a TCP server port to listen on — and the app forwards every NMEA sentence to all enabled recipients in real time. Coordinates can be displayed in WGS-84 or SK-42 (Krassovsky 1940) with three format options: decimal degrees, degrees+minutes, or degrees+minutes+seconds.

## How it works

### NmeaHub

`NmeaHub` is a singleton that holds one `Link` per enabled recipient. Each `Link` owns a single-thread executor and manages its own UDP socket or TCP connection. When a recipient runs in listen mode, `NmeaHub` opens a `ServerSocket` on the configured port and accepts incoming TCP clients; every NMEA sentence is written to all connected clients. `NmeaHub.refresh()` is called whenever the recipient list changes: it shuts down links for removed recipients and opens new ones for added ones.

### Coordinate conversion

`Datum` converts WGS-84 to SK-42 using the Molodensky method with the standard shift parameters (DX = −23.92 m, DY = 141.27 m, DZ = 80.9 m). `Datum.format()` renders the result in D, DM, or DMS notation.

### Recipient storage

`ConsumerStore` serialises the recipient list as a JSON array in `SharedPreferences`. Each recipient carries an id, name, ip, port, protocol (TCP/UDP), enabled flag, and listen flag. The store is read on activity resume and written on every change.

## Run locally

```bash
git clone https://github.com/murpiano/nmea2ip.git
cd nmea2ip
./gradlew assembleDebug
```

Requires Android SDK 26 or newer (API level 26, Android 8.0). Install the generated `app/build/outputs/apk/debug/app-debug.apk` on the device.

## Where things live

```text
app/src/main/java/com/fixpipe/nmeabroadcaster/
├── MainActivity.kt       main screen: GPS status, satellite table, coordinate display
├── ConsumersActivity.kt  recipient list screen: add, edit, remove, toggle
├── NmeaHub.kt            networking singleton: UDP/TCP send and TCP listen
├── Consumer.kt           data class for a single recipient
├── ConsumerStore.kt      SharedPreferences persistence for the recipient list
└── Datum.kt              WGS-84 → SK-42 conversion and coordinate formatting
pc/
└── nmea_server.py        Python utility: receive NMEA sentences on the PC side
```

## CLI

`pc/nmea_server.py` receives NMEA on the PC side.

```text
usage: nmea_server.py [--proto {udp,tcp}] [--port PORT]
  --proto   udp (default) or tcp
  --port    port to listen on (default 10110)
```

```bash
python3 pc/nmea_server.py --proto udp --port 10110
python3 pc/nmea_server.py --proto tcp --port 10110
```

Requires Python 3.8 or newer, standard library only.

## Rough edges

- TCP client mode reconnects on every write failure; there is no exponential backoff.
- The listen-mode server accepts all inbound connections without authentication.
- No background service: the app stops forwarding NMEA when it is in the background and the screen is off.

---

<a href="https://github.com/murpiano"><img src="resources/murpiano-signature.png" alt="Authored by murpiano" height="75"></a>
