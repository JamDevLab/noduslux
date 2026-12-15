<div align="center">

<img src="docs/icon.svg" width="96" alt="">

# NodusLux

### Network tools for Android

**English** · [Deutsch](README.de.md)

[![Release](https://badgen.net/github/tag/JamDevLab/noduslux?label=release)](https://github.com/JamDevLab/noduslux/releases/latest)
[![License: Apache-2.0](https://img.shields.io/badge/License-Apache--2.0-blue)](LICENSE)
[![CI](https://github.com/JamDevLab/noduslux/actions/workflows/ci.yml/badge.svg)](https://github.com/JamDevLab/noduslux/actions/workflows/ci.yml)

</div>

NodusLux is a network diagnostics toolkit for Android: ping, device scan, ports, DNS, Wi-Fi, Bluetooth LE, VPN and mobile network checks in one app. It is meant for people who look after their own networks. Nothing runs in the background; every test starts when you start it. An optional ESP32 module, connected by USB-C or Bluetooth LE, adds Wi-Fi functions a phone cannot do, such as a test access point or monitor mode.

## Features

<p align="center">
  <img src="docs/screenshots/en/1.png" width="19%" alt="Home">
  <img src="docs/screenshots/en/2.png" width="19%" alt="Wi-Fi analyzer">
  <img src="docs/screenshots/en/3.png" width="19%" alt="BLE scanner">
  <img src="docs/screenshots/en/4.png" width="19%" alt="Device list">
  <img src="docs/screenshots/en/5.png" width="19%" alt="Tracker search">
  <br><sub>Screenshots with demo data</sub>
</p>

<p align="center"><img src="docs/features.png" width="100%" alt="Feature overview"></p>

- LAN scan: devices per network, remembered per Wi-Fi (offline devices grey). Names via mDNS, NetBIOS, LLMNR, SSDP and reverse DNS, device type icons, an edit dialog with note, and "query more" for device details.
- Wi-Fi analyzer: channel graph for 2.4, 5 and 6 GHz, 802.11k/v/r, mesh grouping and a roaming test.
- Bluetooth LE: scanner with radar and RSSI history, GATT explorer, beacon sender (iBeacon, Eddystone) and tracker search (AirTag, SmartTag, Tile, Google, DULT) with play sound for non-owner trackers.
- Network tools: ping, traceroute with ASN per hop, DNS lookup, DNS benchmark, whois, public IP, speed test with providers, iperf3, MTU, TLS, HTTP request builder, MQTT with topic tree, SNMP, port scan, IP calculator and Wake-on-LAN with saved devices.
- Checks: VPN, IPv6, captive portal, DNS leak and NTP offset.
- Router: FRITZ!Box via TR-064 (DSL, hosts, Wi-Fi, calls, mesh) and UPnP-IGD.
- **ESP32 module** (USB-C or BLE): firmware update over the air, sub-pages, rename, channel survey and heatmap, pcap export with radiotap, BLE capture, probe (ping, iperf, roaming), Wi-Fi quality log, DHCP check, beacon test SSIDs and flashing your own firmware.

Only scan networks you own or are allowed to test.

## Privacy

- No ads, no tracking, no analytics. Tests only contact the hosts you choose; nothing is sent to the developer.

## Development

Requirements: JDK 17 or newer, Android SDK 36. Android Studio is optional.

```sh
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

Project structure:

- `app/`: the Android app (Kotlin, Jetpack Compose, Material 3)
- `firmware/`: ESP32 firmware (ESP-IDF)
- `protocol/`: messages between app and ESP32, the same over USB and BLE
- `docs/`: design notes, including the [color scheme](docs/design.md)

## Contributing

Issues and pull requests are welcome, see [CONTRIBUTING.md](CONTRIBUTING.md). Please report security issues privately as described in [SECURITY.md](SECURITY.md).

## AI assistance

This project was developed with the help of AI tools (Claude by Anthropic). The maintainer set the requirements, made the design decisions and reviewed and tested the results.

## License

NodusLux is licensed under the [Apache License 2.0](LICENSE) (Apache-2.0). Copyright (C) 2026 JamDevLab.
