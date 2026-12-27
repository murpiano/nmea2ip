<h1><img src="resources/logo/nmea2ip-logo.png" width="48" valign="middle"> NMEA2IP</h1>

Русский&emsp;[English](README.en.md)

<p>
  <img src="docs/screenshot-home-dark-ru.png" width="24.5%"><img src="docs/screenshot-gap.png" width="4" height="1" alt=""><img src="docs/screenshot-receivers-dark-ru.png" width="24.5%"><img src="docs/screenshot-gap.png" width="4" height="1" alt=""><img src="docs/screenshot-home-light-ru.png" width="24.5%"><img src="docs/screenshot-gap.png" width="4" height="1" alt=""><img src="docs/screenshot-receivers-light-ru.png" width="24.5%">
</p>

---

NMEA2IP – приложение для смартфонов Android, которое передаёт сообщения NMEA-0183 от телефона или внешнего USB-приёмника ГНСС устройствам в локальной сети.

[![CI](https://github.com/murpiano/nmea2ip/actions/workflows/android.yml/badge.svg)](https://github.com/murpiano/nmea2ip/actions/workflows/android.yml)
[![Release](https://img.shields.io/github/v/release/murpiano/nmea2ip?color=informational)](https://github.com/murpiano/nmea2ip/releases/latest)
[![License: MIT](https://img.shields.io/badge/license-MIT-informational)](LICENSE)

[Скачать](https://github.com/murpiano/nmea2ip/releases/latest)&emsp;[Демонстрация](https://murpiano.github.io/nmea2ip/)

[Возможности](#возможности)&emsp;[Как это работает](#как-это-работает)&emsp;[Установка](#установка)&emsp;[Разрешения](#разрешения)&emsp;[API](#api)&emsp;[Ограничения](#ограничения)

## Возможности

Приложение показывает текущие координаты GPS, качество решения и количество спутников по системам GPS, ГЛОНАСС, BeiDou, Galileo и QZSS. Выберите встроенный GPS телефона, внешний приёмник ГНСС через USB Type-C или комбинированный режим с автоматическим выбором более качественного источника. Добавьте получателей: UDP, исходящее TCP-подключение или прослушиваемый TCP-порт. Каждое сообщение NMEA передаётся всем включённым получателям в реальном времени. Координаты отображаются в WGS-84 или СК-42 (эллипсоид Красовского 1940) в трёх форматах: градусы; градусы и минуты; градусы, минуты и секунды. Кнопка **?** рядом с последним сообщением NMEA открывает построчную расшифровку его содержимого.

## Как это работает

### Выбор источника

`NmeaForegroundService.kt` читает данные ГНСС телефона и управляет внешним USB-приёмником через `UsbNmeaReader.kt`. Доступные скорости последовательного порта: 4800, 9600, 19200, 38400, 57600 и 115200 бод; по умолчанию – 9600. В комбинированном режиме `NmeaSourceManager.kt` запускает оба источника, оценивает каждую эпоху GGA по типу решения, числу спутников и HDOP, затем передаёт сообщения выбранного источника.

### Демонстрация в браузере

Статическая демонстрация в `demo/` моделирует ГНСС телефона и USB-приёмника, выбор источника, количество спутников и сообщения RMC/GGA. Включите **Симуляция**, затем отключите один из виртуальных сигналов для проверки переключения в комбинированном режиме. Подключения моделируются: демонстрация не запрашивает геопозицию, не обращается к USB и не передаёт TCP/UDP-трафик.

Для локального запуска выполните `python3 -m http.server 4173 --directory demo` и откройте `http://localhost:4173`.

### Подсчёт спутников

`NmeaForegroundService.kt` получает записи `GnssStatus` для каждого отслеживаемого *сигнала*, поэтому многочастотный приёмник может сообщить об одном спутнике дважды. Перед отображением повторы исключаются по `(constellation, svid)`. При единичном нулевом значении предыдущее количество сохраняется до 3 секунд.

## Установка

[Скачать](https://github.com/murpiano/nmea2ip/releases/latest)

### Для пользователей

Нужен Android 8.0 или новее. Скачайте [nmea2ip.apk](https://github.com/murpiano/nmea2ip/releases/latest/download/nmea2ip.apk), откройте на телефоне и разрешите установку из этого источника при запросе.

### Для разработчиков

Нужны Android Studio или инструменты командной строки Android с SDK API 26 или новее, а также устройство или эмулятор с Android 8.0 или новее.

```bash
git clone https://github.com/murpiano/nmea2ip.git
cd nmea2ip
./gradlew assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```

## Разрешения

| Разрешение | Назначение |
|---|---|
| `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION` | Чтение исходных сообщений NMEA и состояния спутников из системного GPS |
| `INTERNET` | Передача NMEA получателям по UDP или TCP |
| `ACCESS_NETWORK_STATE` | Объявлено для доступа к состоянию сети; текущая версия не использует его |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_LOCATION` | Чтение ГНСС и передача данных в фоновом режиме |
| `POST_NOTIFICATIONS` | Уведомление фоновой службы на Android 13 и новее |

При подключении USB-приёмника Android также запрашивает доступ к нему. Приложение не сохраняет координаты и передаёт их только настроенным вами получателям.

## Требования к устройству

| Возможность | Обязательность | Назначение |
|---|---|---|
| GPS / геопозиция | Обязательно | Чтение NMEA и состояния спутников встроенного ГНСС телефона |
| USB Host (OTG) | Необязательно | Внешний USB-приёмник ГНСС во внешнем или комбинированном режиме |

## Проверка

CI выполняет проверку Android на Java 17:

```bash
./gradlew check --no-daemon
```

Проверки браузерной симуляции запускаются без дополнительных пакетов:

```bash
node demo/simulation.test.mjs
```

## API

Сообщения NMEA-0183 передаются по TCP или UDP без изменений, включая контрольную сумму; каждая строка завершается CRLF. По умолчанию указан порт 10110, принятый в OpenCPN и подобных картографических программах. Для каждого получателя можно указать другой порт.

| Режим | Транспорт | Порт по умолчанию | Примечание |
|---|---|---|---|
| Прослушивание (сервер) | TCP | `10110` | Приложение открывает `ServerSocket`; несколько клиентов могут подключаться и получать поток |
| Подключение (клиент) | TCP | `10110` | Подключение к указанным IP и порту, передача потока и переподключение при ошибке записи |
| Подключение (клиент) | UDP | `10110` | Каждое сообщение отправляется отдельной датаграммой на указанные IP и порт |

## Структура проекта

```text
app/src/main/java/com/fixpipe/nmea2ip/
├── MainActivity.kt              главный экран и настройки
├── NmeaForegroundService.kt    чтение ГНСС и USB в фоне
├── NmeaSourceManager.kt        выбор источника: телефон / внешний / комбинированный
└── NmeaHub.kt                  передача UDP/TCP и прослушивание TCP
```

Фоновая служба читает NMEA, менеджер источников выбирает сообщения, а сетевой модуль передаёт их получателям.

## Ограничения

- TCP-клиент переподключается после каждой ошибки записи без увеличения задержки между попытками.
- Сервер TCP принимает подключения без авторизации.

---

<a href="https://github.com/murpiano"><img src="resources/murpiano-signature.gif" alt="Authored by murpiano" height="95"></a>
