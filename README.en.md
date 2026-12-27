<h1><img src="resources/logo/nmea2ip-logo.png" width="48" valign="middle"> NMEA2IP</h1>

[Русский](README.md)&emsp;English

<p>
  <img src="docs/screenshot-home-dark.png" width="24.5%"><img src="docs/screenshot-gap.png" width="4" height="1" alt=""><img src="docs/screenshot-receivers-dark.png" width="24.5%"><img src="docs/screenshot-gap.png" width="4" height="1" alt=""><img src="docs/screenshot-home-light.png" width="24.5%"><img src="docs/screenshot-gap.png" width="4" height="1" alt=""><img src="docs/screenshot-receivers-light.png" width="24.5%">
</p>

---

NMEA2IP is an app for Android phones that streams NMEA-0183 sentences from a phone or external USB GNSS receiver to devices on the local network.

[![CI](https://github.com/murpiano/nmea2ip/actions/workflows/android.yml/badge.svg)](https://github.com/murpiano/nmea2ip/actions/workflows/android.yml)
[![Release](https://img.shields.io/github/v/release/murpiano/nmea2ip?color=informational)](https://github.com/murpiano/nmea2ip/releases/latest)
[![License: MIT](https://img.shields.io/badge/license-MIT-informational)](LICENSE)

[Download](https://github.com/murpiano/nmea2ip/releases/latest)&emsp;[Demo](https://murpiano.github.io/nmea2ip/)

[What you can do](#what-you-can-do)&emsp;[How it works](#how-it-works)&emsp;[Install](#install)&emsp;[Permissions](#permissions)&emsp;[API](#api)&emsp;[Rough edges](#rough-edges)

## What you can do

Open the app to see live GPS coordinates, fix quality, and satellite counts per constellation (GPS, GLONASS, BeiDou, Galileo, QZSS). Choose a source – the phone's built-in GPS, an external GNSS receiver connected over USB Type-C, or combined mode that picks the higher-quality source automatically. Add one or more recipients: a UDP target, a TCP push target, or a TCP listen port. The app forwards every NMEA sentence to all enabled recipients in real time. Coordinates can be displayed in WGS-84 or SK-42 (Krassovsky 1940) with three format options: decimal degrees, degrees+minutes, or degrees+minutes+seconds. Tap the **?** next to the last NMEA message to see each sentence broken down line by line, with a plain-language explanation of what it carries.

## How it works

### Source selection

`NmeaForegroundService.kt` reads the phone's GNSS data and manages the external USB receiver through `UsbNmeaReader.kt`. Selectable USB serial speeds are 4800, 9600, 19200, 38400, 57600, and 115200 baud; 9600 is the default. `NmeaSourceManager.kt` runs both sources in Combined mode, scores each GGA epoch by fix type, satellite count, and HDOP, and forwards the winning source's sentences.

### Browser demo

The static demo in `demo/` simulates phone and USB GNSS receivers, source selection, satellite counts, and RMC/GGA messages. Turn on **Симуляция** to start, then disable either virtual signal to try failover in Combined mode. Receiver connections are simulated: the demo does not access location or USB hardware and does not send TCP/UDP traffic.

Run it locally with `python3 -m http.server 4173 --directory demo`, then open `http://localhost:4173`.

### Satellite counting

`NmeaForegroundService.kt` receives `GnssStatus` entries per tracked *signal*, so a multi-frequency receiver can report the same satellite twice. Counts are deduplicated by `(constellation, svid)` before being shown. A single zero reading is held for up to 3 seconds before the displayed count drops.

## Install

[Download](https://github.com/murpiano/nmea2ip/releases/latest)

### For users

Requires Android 8.0 or newer. Download [nmea2ip.apk](https://github.com/murpiano/nmea2ip/releases/latest/download/nmea2ip.apk), open it on your phone, and allow installation from this source when prompted.

### For developers

Requires Android Studio or the Android command-line tools with SDK API 26 or newer, plus a device or emulator running Android 8.0 or newer.

```bash
git clone https://github.com/murpiano/nmea2ip.git
cd nmea2ip
./gradlew assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```

## Permissions

| Permission | Why |
|---|---|
| `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION` | Read raw NMEA sentences and satellite status from the system GPS stack |
| `INTERNET` | Forward NMEA to recipients over UDP or TCP |
| `ACCESS_NETWORK_STATE` | Declared for network state access; the current app does not use it |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_LOCATION` | Keep GNSS reading and forwarding active while the app is in the background |
| `POST_NOTIFICATIONS` | Show the foreground service notification on Android 13 and newer |

Android also asks for access when a USB receiver is connected. The app does not store coordinates or send them anywhere except the recipients you configure.

## Hardware requirements

| Feature | Required | Used for |
|---|---|---|
| GPS / Location | Yes | Reading NMEA sentences and satellite status from the phone's built-in GNSS |
| USB Host (OTG) | Optional | Connecting an external USB GNSS receiver in External or Combined mode |

## Testing

CI runs the Android verification task on Java 17:

```bash
./gradlew check --no-daemon
```

The browser simulation checks run without additional packages:

```bash
node demo/simulation.test.mjs
```

## API

NMEA-0183 sentences, sent as-is (checksum untouched) over TCP or UDP, each line terminated with CRLF. Port 10110 is the pre-filled default, matching the common convention used by OpenCPN and similar chartplotter software – any port can be set per recipient.

| Mode | Transport | Default port | Notes |
|---|---|---|---|
| Listen (server) | TCP | `10110` | App opens a `ServerSocket`; multiple clients can connect and receive the stream |
| Connect (client) | TCP | `10110` | App connects to a configured IP:port and pushes the stream, reconnecting on write failure |
| Connect (client) | UDP | `10110` | App sends each sentence as a datagram to a configured IP:port |

## Where things live

```text
app/src/main/java/com/fixpipe/nmea2ip/
├── MainActivity.kt              main screen and settings controls
├── NmeaForegroundService.kt    GNSS and USB reading in the background
├── NmeaSourceManager.kt        phone / external / combined source routing
└── NmeaHub.kt                  UDP/TCP send and TCP listen
```

The foreground service reads NMEA data; the source manager selects sentences and the hub forwards them to recipients.

## Rough edges

- TCP client mode reconnects on every write failure with no backoff.
- The TCP listen server accepts connections without authentication.

---

<a href="https://github.com/murpiano"><img src="resources/murpiano-signature.gif" alt="Authored by murpiano" height="95"></a>
