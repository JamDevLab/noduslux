# Firmware

ESP-IDF firmware for a classic ESP32 (DevKit/WROOM with a CP2102 or CH340 USB-serial chip). It talks to the app over USB and Bluetooth LE with the same messages, see [../protocol](../protocol/README.md).

## What it does (protocol 1)

- `hello`: name, firmware version, protocol version and capabilities, so the app can tell old firmware apart.
- `scan`: Wi-Fi networks as the module sees them (2.4 GHz).
- `survey`: channel utilization and deauthentication frames per channel, in promiscuous mode. A phone cannot do this.
- Test access point: WPA2 or open, at most 4 clients, switches itself off after 1 to 60 minutes; the app lists the clients with IP and signal.

Nothing runs without a request from the app. Only use the radio functions on networks and in places where you are allowed to.

Planned: test SSIDs (beacons only), pcap capture, DHCP server search, iperf server, Wake-on-LAN relay, OTA updates over BLE (the partition table already has two app slots).

## Flash from the phone

The app ships this firmware (`app/src/main/assets/firmware`) and writes it over USB-C through the ESP32's ROM bootloader, the same way esptool does: ESP32 tab, "Install firmware". That works for a brand-new board and for updates. If the board does not enter download mode by itself, hold BOOT, press EN/RST, release BOOT and try again.

After changing the firmware, build it and run `tools/copy-firmware.sh` so the app ships the new version.

## Build and flash

Needs [ESP-IDF](https://docs.espressif.com/projects/esp-idf/en/stable/esp32/get-started/) 5.4 or newer (built with 5.5).

```bash
cd firmware
idf.py set-target esp32
idf.py build
idf.py -p /dev/ttyUSB0 flash
```

The log stays at warning level, because the protocol shares UART0 with it. `idf.py monitor` shows the protocol lines; type `{"id":1,"cmd":"hello"}` and Enter to test.

## Files

| File | Purpose |
|---|---|
| `main/main.c` | start, request queue, one worker, `hello`, `stop` |
| `main/proto.c` | minimal JSON for the flat protocol messages, line assembly |
| `main/link_uart.c` | USB link (UART0, 115200 8N1) |
| `main/link_ble.c` | BLE link (Nordic UART Service, NimBLE), pairing with a PIN |
| `main/cmd_wifi.c` | `scan`, `survey`, test access point |
