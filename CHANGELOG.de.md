# Changelog

[English](CHANGELOG.md) · **Deutsch**

Alle wichtigen Änderungen stehen hier. Das Format folgt [Keep a Changelog](https://keepachangelog.com/de/1.1.0/), die Versionsnummern folgen [Semantic Versioning](https://semver.org/lang/de/).

## [Unreleased]

### Sicherheit

- ESP32-Modul, Firmware 0.4.0: Bluetooth-Verbindungen brauchen eine PIN. Bisher konnte jeder in Reichweite das Modul steuern und seine Firmware ersetzen. Die App zeigt die PIN, wenn das Modul über USB-C verbunden ist.

### Behoben

- MQTT: Der Topic-Baum bringt die App bei vielen Nachrichten nicht mehr zum Absturz, und ein übergroßes Paket beendet die Verbindung statt der App.
- Gerätescan: Eine fehlerhafte Adresse in einer UPnP-Antwort bricht die Namenssuche nicht mehr für alle Geräte ab.
- HTTP-Client: Ein ungültiger Header-Name zeigt einen Fehler, statt die App zu beenden.
- Router: Eine fehlerhafte Adresse vom Router zeigt einen Fehler, statt die App zu beenden.
- Mesh: Untereinander verbundene Geräte stehen nur noch einmal in der Liste.
- ESP32-Modul: Der USB-Anschluss wird freigegeben, wenn das Kabel gezogen oder das Verbinden abgebrochen wurde, und ein Bluetooth-Schreibvorgang ohne Antwort zeigt einen Fehler.
- Mit VPN über WLAN zeigt die Startseite nicht mehr die Mobilfunkverbindung.
- Wird ein Werkzeug direkt nach dem Stoppen neu gestartet, bleibt die Stopp-Schaltfläche sichtbar.

## [0.2.1] - 2026-12-23

### Neu

- Port-Scan: Vorauswahl für alle 65535 Ports.
- Offene Ports mit Weboberfläche öffnen sich per Tipp im Browser.

### Geändert

- Geräte-Scan und Port-Scan laufen weiter, wenn du zu einem anderen Bildschirm wechselst. Ein Punkt am Netzwerk-Tab zeigt einen laufenden Scan.

## [0.2.0] - 2026-12-22

### Neu

- Startbildschirm-Widget mit den ersten vier Kacheln der Startseite; ein Tipp öffnet das Werkzeug.

### Geändert

- Geräte-Scan und Port-Scan sind um ein Vielfaches schneller, gefundene Geräte erscheinen schon während des Scans in der Liste.
- Bluetooth: Das gewählte Gerät öffnet sich in einem Sheet, die Liste bleibt an ihrem Platz; Tracker-Suche und Test-Beacon sitzen in der Chip-Zeile.
- Die Kacheln der Startseite brauchen weniger Layout-Arbeit, das hilft bei vielen Kacheln.

## [0.1.0] - 2026-12-15

### Neu

- Startseite mit dem aktiven Netz (Art, Name, Signal, IP, Gateway, DNS, Subnetz) und anpassbaren Werkzeug-Kacheln (Reihenfolge, ein/aus).
- Werkzeuge: Ping mit Live-Statistik, Geräte-Scan mit gespeicherter Geräteliste je Netz (offline Geräte grau, neue markiert), TCP-Port-Scan, DNS-Abfrage mit Rückwärts-Namen, Wake-on-LAN und IP-Rechner.
- Einstellungen: helles, dunkles oder System-Design, optional Material-You-Farben, Über-Bereich.
- Projektgerüst: Compose-App mit dem NodusLux-Farbschema (hell, dunkel, optional Material You) und der gemeinsamen Qualitätsskala für Signal, Latenz, Paketverlust und Kanalauslastung.
- LAN-Scan mit Namensauflösung (mDNS, NetBIOS, LLMNR, SSDP, Reverse-DNS), Geräte-Icons, Bearbeiten-Dialog mit Notiz und „Mehr abfragen“ für Gerätedetails.
- WLAN-Analyzer mit Kanalgrafik (2,4, 5, 6 GHz), 802.11k/v/r-Chips, Mesh-Gruppierung und Roaming-Test.
- BLE-Scanner mit Radar, RSSI-Verlauf, GATT-Explorer, Beacon-Sender und Tracker-Suche (AirTag, SmartTag, Tile, Google, DULT) mit Ton abspielen.
- Netzwerk-Werkzeuge: Traceroute mit ASN, DNS-Benchmark, Whois, öffentliche IP, Speedtest mit Anbietern, iperf3, MTU, TLS, HTTP-Request-Editor, MQTT mit Baum, SNMP, gespeicherte Wake-on-LAN-Geräte.
- Checks: VPN, IPv6, Captive Portal, DNS-Leak und NTP-Abweichung.
- Router-Werkzeuge: FRITZ!Box (TR-064: DSL, Hosts, WLAN, Anrufe, Mesh) und UPnP-IGD.
- ESP32-Modul über USB-C und BLE: Firmware 0.2.x/0.3.0 mit OTA, Unterseiten, Umbenennen, Kanalmessung und Heatmap, pcap mit Radiotap, BLE-Mitschnitt, Probe (Ping, iperf, Roaming), WLAN-Qualitätslog, DHCP-Check, Beacon-Test-SSIDs und eigene Firmware flashen.

### Geändert

- Neues Launcher-Icon (Sechseck-Netz mit Sender, dunkles Schema, monochrome Variante).
- Werkzeuge sind gruppiert; die Liste behält Scrollposition und offene Gruppen.

### Behoben

- WLAN-Scan: Die Berechtigung `CHANGE_WIFI_STATE` ist deklariert, zwischengespeicherte Ergebnisse werden weiter gelesen und der Receiver mit explizitem Flag registriert.
- BLE: Ein Tipp auf ein Gerät landet nicht mehr bei einem anderen (Zeilen nach Adresse geschlüsselt).
- VPN-Check: Vollständiger Tunnel wird an der Abdeckung öffentlicher Adressen erkannt (etwa Tailscale-Exit-Node), ausgeschlossene Routen werden übersprungen.

[0.2.1]: https://github.com/JamDevLab/noduslux/releases/tag/v0.2.1
[0.2.0]: https://github.com/JamDevLab/noduslux/releases/tag/v0.2.0
[0.1.0]: https://github.com/JamDevLab/noduslux/releases/tag/v0.1.0
