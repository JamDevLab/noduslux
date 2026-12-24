# Changelog

**English** · [Deutsch](CHANGELOG.de.md)

All notable changes are documented here. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), versions follow [Semantic Versioning](https://semver.org/).

## [Unreleased]

### Security

- ESP32 module, firmware 0.4.0: Bluetooth connections need a PIN. Before, anyone in range could control the module and replace its firmware. The app shows the PIN when the module is connected over USB-C.

### Fixed

- MQTT: the topic tree no longer crashes the app while many messages arrive, and an oversized packet ends the connection instead of the app.
- Device scan: a malformed address in a UPnP reply no longer stops the name search for all devices.
- HTTP client: an invalid header name shows an error instead of closing the app.
- Router: a malformed address from the router shows an error instead of closing the app.
- Mesh: devices linked with each other are listed once.
- ESP32 module: the USB port is released after the cable was pulled or connecting was cancelled, and a Bluetooth write without an answer shows an error.
- With a VPN over Wi-Fi, the home screen no longer shows the mobile connection.
- Restarting a tool right after stopping it keeps the stop button.

## [0.2.1] - 2026-12-23

### Added

- Port scan: preset for all 65535 ports.
- Open ports with a web interface open in the browser with a tap.

### Changed

- Device scan and port scan keep running when you switch to another screen. A badge on the Network tab shows a running scan.

## [0.2.0] - 2026-12-22

### Added

- Home screen widget with the first four home tiles; a tap opens the tool.

### Changed

- Device scan and port scan are several times faster, and found devices appear in the list while the scan runs.
- Bluetooth: the chosen device opens in a sheet so the list stays in place; tracker search and test beacon moved into the chip row.
- Home tiles need less layout work, which helps with many tiles.

## [0.1.0] - 2026-12-15

### Added

- Home screen with the active network (type, name, signal, IP, gateway, DNS, subnet) and customizable tool tiles (order, show/hide).
- Tools: ping with live statistics, device scan with a stored device list per network (offline devices shown grey, new ones marked), TCP port scan, DNS lookup with reverse names, Wake-on-LAN and IP calculator.
- Settings: light, dark or system theme, optional Material You colors, about section.
- Project skeleton: Compose app with the NodusLux color scheme (light, dark, optional Material You) and the shared quality scale for signal, latency, packet loss and channel utilization.
- LAN scan name resolution (mDNS, NetBIOS, LLMNR, SSDP, reverse DNS), device icons, edit dialog with note and "query more" device details.
- Wi-Fi analyzer with channel graph (2.4, 5, 6 GHz), 802.11k/v/r chips, mesh grouping and a roaming test.
- BLE scanner with radar, RSSI history, GATT explorer, beacon sender and tracker search (AirTag, SmartTag, Tile, Google, DULT) with play sound.
- Network tools: traceroute with ASN, DNS benchmark, whois, public IP, speed test with providers, iperf3, MTU, TLS, HTTP request builder, MQTT with tree, SNMP, saved Wake-on-LAN devices.
- Checks: VPN, IPv6, captive portal, DNS leak and NTP offset.
- Router tools: FRITZ!Box (TR-064: DSL, hosts, Wi-Fi, calls, mesh) and UPnP-IGD.
- ESP32 module over USB-C and BLE: firmware 0.2.x/0.3.0 with OTA, sub-pages, rename, channel survey and heatmap, pcap with radiotap, BLE capture, probe (ping, iperf, roaming), Wi-Fi quality log, DHCP check, beacon test SSIDs and custom firmware flashing.

### Changed

- New launcher icon (hexagon network with a transmitter, dark scheme, monochrome variant).
- Tools are grouped; the tool list keeps its scroll position and open groups.

### Fixed

- Wi-Fi scan: the `CHANGE_WIFI_STATE` permission is declared, cached results are still read and the receiver is registered with an explicit flag.
- BLE: tapping a device no longer lands on another one (rows are keyed by address).
- VPN check: full tunnel is detected by coverage of public addresses (for example a Tailscale exit node), excluded routes are skipped.

[0.2.1]: https://github.com/JamDevLab/noduslux/releases/tag/v0.2.1
[0.2.0]: https://github.com/JamDevLab/noduslux/releases/tag/v0.2.0
[0.1.0]: https://github.com/JamDevLab/noduslux/releases/tag/v0.1.0
