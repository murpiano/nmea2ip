<h1><img src="resources/logo/nmea2ip-logo.png" width="48" valign="middle"> NMEA2IP</h1>

<p>
  <img src="docs/screenshot-home-dark.png" height="380">
  <img src="docs/screenshot-receivers-dark.png" height="380">
  <img src="docs/screenshot-home-light.png" height="380">
  <img src="docs/screenshot-receivers-light.png" height="380">
</p>

---

Streams NMEA sentences – NMEA-0183, the standard text format defined by the National Marine Electronics Association that GPS/GNSS receivers use to report position, satellites, and course – from a phone or external USB GNSS receiver to any device on the local network.

[![CI](https://github.com/murpiano/nmea2ip/actions/workflows/android.yml/badge.svg)](https://github.com/murpiano/nmea2ip/actions/workflows/android.yml)
[![Release](https://img.shields.io/github/v/release/murpiano/nmea2ip?color=informational)](https://github.com/murpiano/nmea2ip/releases/latest)
[![License: MIT](https://img.shields.io/badge/license-MIT-informational)](LICENSE)

[Download](https://github.com/murpiano/nmea2ip/releases/latest)

[What you can do](#what-you-can-do) · [How it works](#how-it-works) · [Install](#install) · [Permissions](#permissions) · [API](#api) · [Rough edges](#rough-edges)

## What you can do

Open the app to see live GPS coordinates, fix quality, and satellite counts per constellation (GPS, GLONASS, BeiDou, Galileo, QZSS). Choose a source – the phone's built-in GPS, an external GNSS receiver connected over USB Type-C, or combined mode that picks the higher-quality source automatically. Add one or more recipients: a UDP target, a TCP push target, or a TCP listen port. The app forwards every NMEA sentence to all enabled recipients in real time. Coordinates can be displayed in WGS-84 or SK-42 (Krassovsky 1940) with three format options: decimal degrees, degrees+minutes, or degrees+minutes+seconds. Tap the **?** next to the last NMEA message to see each sentence broken down line by line, with a plain-language explanation of what it carries.

## How it works

### Source selection

Three modes are available from the selector row in the main screen. **Phone** uses the Android Location API and passes all raw NMEA sentences from the system GNSS stack. **External** reads from a USB serial GNSS receiver (CDC ACM, CP210x, FTDI, CH34x, PL2303) at 9600 baud; Android prompts for permission when the device is plugged in. **Combined** runs both sources simultaneously, scores each GGA epoch by fix type, satellite count, and HDOP, and forwards the winning stream to recipients; the active source is shown in the status line.

### Satellite counting

`GnssStatus` reports one entry per tracked *signal*, not per physical satellite – a multi-frequency receiver can report the same satellite twice. Counts are deduplicated by `(constellation, svid)` before being shown. A single zero reading is also held for up to 3 seconds before the displayed count drops, so a momentary signal dip doesn't flash the indicator to zero and back.

## Install

### For users

Requires Android 8.0 or newer. [Download](https://github.com/murpiano/nmea2ip/releases/latest) the `.apk`, open it on your phone, and allow "install from this source" when asked – that's it.

### For developers

Requires Android SDK and a device or emulator running API 26 (Android 8.0) or newer.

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
| `ACCESS_NETWORK_STATE` | Check network availability before opening sockets |
| USB Host (feature flag) | Connect to an external GNSS receiver over USB Type-C |

The app does not store coordinates, does not transmit data to any server, and does not use the network for anything other than forwarding NMEA to the recipients you configure.

## Hardware requirements

| Feature | Required | Used for |
|---|---|---|
| GPS / Location | Yes | Reading NMEA sentences and satellite status from the phone's built-in GNSS |
| USB Host (OTG) | Optional | Connecting an external USB GNSS receiver in External or Combined mode |

## API

NMEA-0183 sentences, sent as-is (checksum untouched) over TCP or UDP, each line terminated with CRLF. Port 10110 is the pre-filled default, matching the common convention used by OpenCPN and similar chartplotter software – any port can be set per recipient.

| Mode | Transport | Notes |
|---|---|---|
| Listen (server) | TCP | App opens a `ServerSocket`; any number of clients can connect and receive the stream |
| Connect (client) | TCP | App connects to a fixed IP:port and pushes the stream, reconnecting on write failure |
| Connect (client) | UDP | App sends each sentence as a datagram to a fixed IP:port |

## Where things live

```text
app/src/main/java/com/fixpipe/nmeabroadcaster/
├── MainActivity.kt         main screen: GPS status, satellite bars, coordinate display
├── ConsumersActivity.kt    recipient list: add, edit, remove, toggle
├── NmeaHub.kt              networking singleton: UDP/TCP send and TCP listen
├── NmeaSourceManager.kt    source routing: phone / external / combined logic
├── UsbNmeaReader.kt        USB serial reader for external GNSS receivers
├── NmeaParser.kt           GGA/RMC parser for fix quality scoring
├── NmeaExplainer.kt        plain-language explanations for the NMEA breakdown popup
├── Consumer.kt             recipient data class
├── ConsumerStore.kt        SharedPreferences persistence for recipients
└── Datum.kt                WGS-84 → SK-42 conversion and coordinate formatting
```

## Rough edges

- TCP client mode reconnects on every write failure with no backoff.
- The TCP listen server accepts connections without authentication.

---

<a href="https://github.com/murpiano"><img src="resources/murpiano-signature.gif" alt="Authored by murpiano" height="95"></a>
