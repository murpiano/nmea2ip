![nmea2ip](docs/screenshot.jpg)

# nmea2ip

Streams NMEA sentences from a phone or external USB GNSS receiver to any device on the local network. Built with Kotlin for Android.

[![License: MIT](https://img.shields.io/badge/license-MIT-informational)](LICENSE)

[What you can do](#what-you-can-do) · [How it works](#how-it-works) · [Run locally](#run-locally) · [Permissions](#permissions) · [Rough edges](#rough-edges)

## What you can do

Open the app to see live GPS coordinates, fix quality, and satellite counts per constellation (GPS, GLONASS, BeiDou, Galileo, QZSS). Choose a source — the phone's built-in GPS, an external GNSS receiver connected over USB Type-C, or combined mode that picks the higher-quality source automatically. Add one or more recipients: a UDP target, a TCP push target, or a TCP listen port. The app forwards every NMEA sentence to all enabled recipients in real time. Coordinates can be displayed in WGS-84 or SK-42 (Krassovsky 1940) with three format options: decimal degrees, degrees+minutes, or degrees+minutes+seconds.

## How it works

### Source selection

Three modes are available from the selector row in the main screen. **Phone** uses the Android Location API and passes all raw NMEA sentences from the system GNSS stack. **External** reads from a USB serial GNSS receiver (CDC ACM, CP210x, FTDI, CH34x, PL2303) at 9600 baud; Android prompts for permission when the device is plugged in. **Combined** runs both sources simultaneously, scores each GGA epoch by fix type, satellite count, and HDOP, and forwards the winning stream to recipients; the active source is shown in the status line.

### NmeaHub

`NmeaHub` is a singleton that holds one `Link` per enabled recipient. Each `Link` owns a single-thread executor and manages its own UDP socket or TCP connection. When a recipient runs in listen mode, `NmeaHub` opens a `ServerSocket` on the configured port and accepts incoming TCP clients. `NmeaHub.refresh()` is called whenever the recipient list changes.

### Coordinate conversion

`Datum` converts WGS-84 to SK-42 using the Molodensky method with the standard shift parameters (DX = −23.92 m, DY = 141.27 m, DZ = 80.9 m) and renders the result in D, DM, or DMS notation.

## Run locally

Requires Android SDK and a device or emulator running API 26 (Android 8.0) or newer.

```bash
git clone https://github.com/murpiano/nmea2ip.git
cd nmea2ip
./gradlew assembleDebug
```

Install on a connected device:

```bash
adb install app/build/outputs/apk/debug/app-debug.apk
```

Or copy the APK manually and open it on the device.

## Releases

Android APKs and Windows applications are published in [GitHub Releases](https://github.com/murpiano/nmea2ip/releases). Download the `.apk` or `-windows-x64.exe` and its matching `.sha256` checksum. APKs install manually and are not distributed through Google Play. The Windows `.exe` opens the tray receiver directly; it is currently unsigned, so Windows may show an unknown-publisher warning.

## Permissions

| Permission | Why |
|---|---|
| `ACCESS_FINE_LOCATION` | Read raw NMEA sentences and satellite status from the system GPS stack |
| `INTERNET` | Forward NMEA to recipients over UDP or TCP |
| `ACCESS_NETWORK_STATE` | Check network availability before opening sockets |
| USB Host (feature flag) | Connect to an external GNSS receiver over USB Type-C |

The app does not store coordinates, does not transmit data to any server, and does not use the network for anything other than forwarding NMEA to the recipients you configure.

## Where things live

```text
app/src/main/java/com/fixpipe/nmeabroadcaster/
├── MainActivity.kt         main screen: GPS status, satellite bars, coordinate display
├── ConsumersActivity.kt    recipient list: add, edit, remove, toggle
├── NmeaHub.kt              networking singleton: UDP/TCP send and TCP listen
├── NmeaSourceManager.kt    source routing: phone / external / combined logic
├── UsbNmeaReader.kt        USB serial reader for external GNSS receivers
├── NmeaParser.kt           GGA/RMC parser for fix quality scoring
├── Consumer.kt             recipient data class
├── ConsumerStore.kt        SharedPreferences persistence for recipients
└── Datum.kt                WGS-84 → SK-42 conversion and coordinate formatting
pc/
├── nmea_server.py          Python utility: receive NMEA sentences on the PC side
└── requirements.txt        Dependencies for the optional Windows tray interface
```

### PC receiver in the system tray

The terminal receiver remains available as before. For a small Windows tray application with a right-click menu and settings window, download `nmea2ip-vX.Y.Z-windows-x64.exe` from [GitHub Releases](https://github.com/murpiano/nmea2ip/releases). No Python installation is needed. To run it from source instead:

```bash
python -m pip install -r pc/requirements.txt
python pc/nmea_server.py --tray
```

Right-click the tray icon to open **Settings**, start or stop reception, or exit. The settings window uses UDP by default on port `10110`; applying settings restarts the receiver when needed. Its interactive **Authored by murpiano** badge links to the author profile and reacts to the cursor.

## Rough edges

- TCP client mode reconnects on every write failure with no backoff.
- The TCP listen server accepts connections without authentication.
- No background service: forwarding stops when the screen is off.
- External USB baud rate is fixed at 9600; receivers configured at other rates need a manual change in `UsbNmeaReader`.
- Combined mode picks the winner per GGA epoch; a brief mix of sentences from both sources may appear during switchover.

---

<a href="https://github.com/murpiano"><img src="resources/murpiano-signature.png" alt="Authored by murpiano" height="75"></a>
