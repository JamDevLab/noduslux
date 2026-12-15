<div align="center">

<img src="docs/icon.svg" width="96" alt="">

# NodusLux

### Netzwerk-Werkzeuge für Android

[English](README.md) · **Deutsch**

[![Release](https://badgen.net/github/tag/JamDevLab/noduslux?label=release)](https://github.com/JamDevLab/noduslux/releases/latest)
[![Lizenz: Apache-2.0](https://img.shields.io/badge/License-Apache--2.0-blue)](LICENSE)
[![CI](https://github.com/JamDevLab/noduslux/actions/workflows/ci.yml/badge.svg)](https://github.com/JamDevLab/noduslux/actions/workflows/ci.yml)

</div>

NodusLux ist ein Werkzeugkasten zur Netzwerk-Diagnose für Android: Ping, Geräte-Scan, Ports, DNS, WLAN, Bluetooth LE, VPN- und Mobilfunk-Checks in einer App. Er richtet sich an alle, die ihr eigenes Netz betreuen. Nichts läuft im Hintergrund; jeder Test startet erst, wenn du ihn startest. Ein optionales ESP32-Modul, angeschlossen per USB-C oder Bluetooth LE, ergänzt WLAN-Funktionen, die ein Handy nicht kann, etwa einen Test-Access-Point oder den Monitor-Modus.

## Funktionen

<p align="center">
  <img src="docs/screenshots/en/1.png" width="19%" alt="Start">
  <img src="docs/screenshots/en/2.png" width="19%" alt="WLAN-Analyzer">
  <img src="docs/screenshots/en/3.png" width="19%" alt="BLE-Scanner">
  <img src="docs/screenshots/en/4.png" width="19%" alt="Geräteliste">
  <img src="docs/screenshots/en/5.png" width="19%" alt="Tracker-Suche">
  <br><sub>Screenshots mit Demodaten</sub>
</p>

<p align="center"><img src="docs/features.png" width="100%" alt="Funktionsübersicht"></p>

- LAN-Scan: Geräte je Netz, je WLAN gespeichert (offline Geräte grau). Namen über mDNS, NetBIOS, LLMNR, SSDP und Reverse-DNS, Geräte-Icons, Bearbeiten-Dialog mit Notiz und „Mehr abfragen“ für Gerätedetails.
- WLAN-Analyzer: Kanalgrafik für 2,4, 5 und 6 GHz, 802.11k/v/r, Mesh-Gruppierung und Roaming-Test.
- Bluetooth LE: Scanner mit Radar und RSSI-Verlauf, GATT-Explorer, Beacon-Sender (iBeacon, Eddystone) und Tracker-Suche (AirTag, SmartTag, Tile, Google, DULT) mit Ton abspielen bei fremden Trackern.
- Netzwerk-Werkzeuge: Ping, Traceroute mit ASN je Hop, DNS-Abfrage, DNS-Benchmark, Whois, öffentliche IP, Speedtest mit Anbietern, iperf3, MTU, TLS, HTTP-Request-Editor, MQTT mit Themenbaum, SNMP, Port-Scan, IP-Rechner und Wake-on-LAN mit gespeicherten Geräten.
- Checks: VPN, IPv6, Captive Portal, DNS-Leak und NTP-Abweichung.
- Router: FRITZ!Box über TR-064 (DSL, Hosts, WLAN, Anrufe, Mesh) und UPnP-IGD.
- **ESP32-Modul** (USB-C oder BLE): Firmware-Update über die Luft, Unterseiten, Umbenennen, Kanalmessung und Heatmap, pcap-Export mit Radiotap, BLE-Mitschnitt, Probe (Ping, iperf, Roaming), WLAN-Qualitätslog, DHCP-Check, Beacon-Test-SSIDs und eigene Firmware flashen.

Scanne nur Netze, die dir gehören oder die du testen darfst.

## Datenschutz

- Keine Werbung, kein Tracking, keine Analyse. Tests sprechen nur die Hosts an, die du auswählst; nichts geht an den Entwickler.

## Entwicklung

Voraussetzungen: JDK 17 oder neuer, Android SDK 36. Android Studio ist optional.

```sh
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

Aufbau:

- `app/`: die Android-App (Kotlin, Jetpack Compose, Material 3)
- `firmware/`: ESP32-Firmware (ESP-IDF)
- `protocol/`: Nachrichten zwischen App und ESP32, gleich über USB und BLE
- `docs/`: Design-Notizen, darunter das [Farbschema](docs/design.md)

## Mitwirken

Issues und Pull Requests sind willkommen, siehe [CONTRIBUTING.md](CONTRIBUTING.md). Sicherheitslücken bitte privat melden, wie in [SECURITY.md](SECURITY.md) beschrieben.

## KI-Unterstützung

Dieses Projekt wurde mit Hilfe von KI-Werkzeugen (Claude von Anthropic) entwickelt. Der Maintainer hat die Anforderungen festgelegt, die Designentscheidungen getroffen und die Ergebnisse geprüft und getestet.

## Lizenz

NodusLux steht unter der [Apache License 2.0](LICENSE) (Apache-2.0). Copyright (C) 2026 JamDevLab.
