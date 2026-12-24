# Protocol

The message format between the app and the ESP32 module. It is the same over USB serial and Bluetooth LE, so the app has one code path for both links.

Protocol version: **1**.

## Framing

- One JSON object per line, UTF-8, ended by `\n`. A line is at most 1024 bytes.
- Lines that do not start with `{` are ignored. The ESP32 prints its boot log on the same serial port, so the app must skip it.
- **USB:** 115200 baud, 8N1, no flow control. The app does not touch DTR/RTS: on most DevKits they reset the board.
- **Bluetooth LE:** Nordic UART Service. The module advertises the name `NodusLux-XXXX` (last 2 bytes of its MAC) and the service UUID.

  | Characteristic | UUID | Direction |
  |---|---|---|
  | Service | `6e400001-b5a3-f393-e0a9-e50e24dcca9e` | |
  | RX | `6e400002-b5a3-f393-e0a9-e50e24dcca9e` | app → module, write |
  | TX | `6e400003-b5a3-f393-e0a9-e50e24dcca9e` | module → app, notify |

  A line can span several writes or notifications; only `\n` ends it.

### Pairing (since firmware 0.4.0)

Both characteristics need an encrypted link that was paired with a PIN (LE Secure Connections, passkey entry; the module "displays", the phone types). Writes and subscriptions of an unpaired phone fail with "insufficient authentication", and Android then asks for the PIN.

- The six-digit PIN is random. The module reports it as `pin` in the `hello` reply over USB and never over Bluetooth.
- It is replaced after every successful pairing and after three attempts, because each attempt reveals a part of it. Reconnect over USB to read the new one.
- The module remembers three phones, also after a restart. A fourth replaces the oldest.

Firmware before 0.4.0 accepts every phone in range without pairing, including firmware updates.

## Requests, replies, events

The app sends requests with a number `id` and a command `cmd`; arguments sit next to them.

```json
{"id":7,"cmd":"survey","dwell":200}
```

Every request gets exactly one reply with the same `id`:

```json
{"id":7,"ok":true}
{"id":7,"ok":false,"error":"busy"}
```

Error codes: `unknown_cmd`, `bad_args`, `busy` (another command still runs), `failed`.

Long commands stream **events** before their reply. Events have `ev` instead of `id`:

```json
{"ev":"survey","ch":6,"frames":412,"busy":37,"deauth":0}
```

The module handles one request at a time. `stop` is the exception: it is accepted while another command runs and ends it.

## Commands

### `hello`: first message after connecting

```json
{"id":1,"cmd":"hello","proto":1}
{"id":1,"ok":true,"name":"NodusLux","board":"esp32","fw":"0.1.0","proto":1,"mac":"24:6f:28:aa:bb:cc","caps":["scan","survey","ap"]}
```

`proto` is the protocol version the module speaks; `caps` lists the commands beyond `hello` and `stop`. The app compares `fw` with the firmware it ships and offers an update when the module is older. A module with a higher `proto` than the app knows asks for an app update instead. **These fields never change meaning**, so old firmware stays detectable.

### `scan`: Wi-Fi networks as the module sees them

One event per network (a single reply line would exceed 1024 bytes), then the reply with the count.

```json
{"id":2,"cmd":"scan"}
{"ev":"net","ssid":"Heimnetz","bssid":"aa:bb:cc:dd:ee:ff","ch":6,"rssi":-48,"auth":"wpa2"}
{"id":2,"ok":true,"count":1}
```

`auth`: `open`, `wep`, `wpa`, `wpa2`, `wpa3`, `wpa2_wpa3`, `owe`, `ent`, `other`. Hidden networks have an empty `ssid`. 2.4 GHz only (classic ESP32), at most 30 networks.

### `survey`: channel utilization and deauth frames

The module listens in promiscuous mode on each channel for `dwell` ms (50 to 1000, default 200) and reports one event per channel.

```json
{"id":3,"cmd":"survey","dwell":200,"channels":[1,6,11]}
{"ev":"survey","ch":1,"frames":412,"busy":37,"deauth":0}
...
{"id":3,"ok":true}
```

`channels` is optional (default 1 to 13). While the test access point runs, `survey` answers `busy`: hopping channels would cut off its clients. `busy` is the estimated air time in percent (frame length and data rate of every received frame), `deauth` counts deauthentication and disassociation frames. Many deauth frames on a channel hint at a jamming attack or a faulty access point.

### `ap_start`, `ap_stop`, `ap_clients`: test access point

```json
{"id":4,"cmd":"ap_start","ssid":"NodusLux-Test","pass":"testtest","ch":6,"minutes":10}
{"id":4,"ok":true}
{"id":5,"cmd":"ap_clients"}
{"id":5,"ok":true,"clients":[{"mac":"aa:bb:cc:dd:ee:01","ip":"192.168.4.2","rssi":-41}]}
{"id":6,"cmd":"ap_stop"}
{"id":6,"ok":true}
```

WPA2 with a password of 8 to 63 characters, or open without `pass`. The access point switches itself off after `minutes` (1 to 60, default 10). `ap_start` while it runs restarts it with the new settings.

### `stop`

Ends a running `survey` and the access point. Always answers `ok`.

## Additions in firmware 0.2.0 (still protocol 1)

New commands are announced in `caps` of the `hello` reply; the app shows a tool only when its cap is listed, so 0.1.0 modules keep working. Additional error codes: `not_joined`, `not_found`, `auth_failed`, `timeout`, `stopped`, `not_started`, `invalid_image`.

### `join`, `leave`, `net` (cap `join`): the module as a client in a network

```json
{"id":8,"cmd":"join","ssid":"Heimnetz","pass":"secret"}
{"id":8,"ok":true,"ssid":"Heimnetz","ip":"192.168.1.40","mask":"255.255.255.0","gw":"192.168.1.1","dns":"192.168.1.1","bssid":"aa:bb:cc:dd:ee:ff","ch":6,"rssi":-50}
```

The password is kept in RAM only. `leave` disconnects and forgets it. `net` answers `"joined":false` or the fields above with `"joined":true`.

### `dhcp` (cap `dhcp`): DHCP server search

Needs `join`. Sends one DHCPDISCOVER with a random, locally administered client address and the broadcast flag, collects offers for `wait` ms (500 to 10000, default 3000). One `dhcp` event per server, then the reply with `count`. Port 68 belongs to the module's own DHCP client, so the module releases its lease, keeps its address statically during the search, and starts its client again afterwards.

```json
{"ev":"dhcp","server":"192.168.1.1","offer":"192.168.1.77","mask":"255.255.255.0","router":"192.168.1.1","dns":"192.168.1.1","lease":86400}
```

### `iperf` (cap `iperf`): TCP throughput sink

Needs `join` or the test access point. Listens on `port` (default 5001) for `wait` seconds (5 to 300), accepts one client (iperf 2 or any TCP sender) and discards what arrives: `{"ev":"listen","ip":...,"port":...}`, then `{"ev":"iperf","sec":1,"kbps":9800}` per second, and the reply `bytes`, `ms`, `kbps`. Ends when the client closes, after 120 s, or on `stop`.

### `wol` (cap `wol`): Wake-on-LAN relay

Needs `join`. `{"cmd":"wol","mac":"aa:bb:cc:dd:ee:ff"}` sends the magic packet to 255.255.255.255:9.

### `pcap` (cap `pcap`): frame capture

`ch` (1 to 13), `filter` (`mgmt`, `data`, `all`), `seconds` (1 to 300), `max` frames (1 to 20000). One event per frame without FCS, cut to 256 bytes: `{"ev":"pkt","t":<module µs, 32 bit>,"len":<original length>,"rssi":-40,"d":"<base64>"}`. The reply has `count` and `dropped` (frames lost because the link is slower than the air). The app writes pcap with link type 105. Not while the test access point runs.

### `beacon` (cap `beacon`): test SSIDs

`ssids` (since firmware 0.2.1): array of 1 to 4 names, 1 to 32 bytes each, used exactly as given; wrong length or type answers `bad_args`. Without `ssids` (and for older firmware, which ignores it): `ssid` (up to 24 characters) and `count` 1 to 4 (names get `-1` to `-4`). Also `ch`, `minutes` 1 to 10. Beacon frames only, open, from locally administered BSSIDs; nobody can connect. Not while joined or while the test access point runs. Ends after `minutes` or on `stop`.

### `ota_begin`, `ota_data`, `ota_end`, `ota_abort` (cap `ota`): update over the link

`ota_begin` with `size` erases the other app slot and answers the `chunk` size in raw bytes (720). `ota_data` carries `seq` (from 0) and `d` (base64 of one chunk); a repeated last `seq` is acknowledged without writing it twice. `ota_end` checks the image (checksum, SHA-256), makes the new slot the boot slot, answers `ok` and restarts after 500 ms. Until then the old firmware stays in place. Only the app image (`noduslux.bin`) goes this way; bootloader and partition table change only over USB.

## Additions in firmware 0.3.0 (still protocol 1)

Announced in `caps` like before; older modules simply lack the caps and the app hides the tools.

### `name` (cap `name`): the module's own name

`{"cmd":"name"}` answers the current name, `{"cmd":"name","name":"Werkstatt"}` stores a new one (1 to 24 bytes UTF-8, no control characters, else `bad_args`) in NVS; an empty `name` restores the default. The reply is `{"ok":true,"name":"Werkstatt"}`. The name is reported in `hello` (`name` is `NodusLux` while unset), and it is the Bluetooth LE name from the next advertising start on (`NodusLux-XXXX` while unset). The app finds modules by the service UUID, not by name, so renamed modules stay discoverable.

### `wlog` (cap `wlog`): Wi-Fi quality log

Needs `join`. `minutes` (1 to 30, default 5), `every` seconds (1 to 10, default 2). Per sample one event, then the reply with `samples` and `lost`:

```json
{"ev":"wlog","n":0,"rssi":-57,"ch":6,"rtt":23}
{"id":9,"ok":true,"samples":150,"lost":2}
```

`rtt` is the ICMP round trip to the gateway in tenths of a millisecond, `-1` for no answer within 1 s. `rssi` and `ch` are 0 when the module lost the access point. Ends after `minutes` or on `stop`. Started only by the app's button. TX retry counters are not exposed by the Wi-Fi driver and are not reported.

### `blescan` (cap `blescan`): Bluetooth LE advertising capture

`seconds` (1 to 120, default 20), `max` reports (1 to 5000, default 500), `active` (0 passive, 1 sends scan requests to get scan responses). One event per received advertisement, then the reply with `count` and `dropped` (reports lost because the link is slower than the air):

```json
{"ev":"adv","t":123456,"a":"aa:bb:cc:dd:ee:01","at":1,"et":0,"rssi":-60,"d":"02010606094e6f647573"}
```

`t` module milliseconds since boot, `a` address (most significant byte first), `at` address type (0 public, 1 random), `et` HCI report type (0 ADV_IND, 1 ADV_DIRECT_IND, 2 ADV_SCAN_IND, 3 ADV_NONCONN_IND, 4 SCAN_RSP), `d` advertising data as hex (at most 31 bytes). The app writes pcap link type 256 (BLE link layer with pseudo header) rebuilt from these fields; the radio channel and CRC are not known.

### `ping` (cap `ping`): ping from the module

Needs `join`. `host` (IPv4 address or name, resolved on the module's DNS), `count` 1 to 20 (default 4), one echo per second, 1 s timeout. One event per echo `{"ev":"ping","seq":0,"rtt":23}` (`rtt` in tenths of a millisecond, `-1` lost), then the reply with `sent`, `lost`, `min`, `avg`, `max` (same unit, `-1` without any answer). Unresolvable names answer `not_found`. Throughput from the module's position uses the existing `iperf`.

### `roam` (cap `roam`): roaming log

Needs `join`, `minutes` 1 to 30 (default 10). Watches the connected access point twice a second and reconnects (best access point of the network) when the connection drops. One event per change of BSSID, or per gap of more than 1.5 s on the same BSSID:

```json
{"ev":"roam","from":"aa:bb:cc:dd:ee:01","to":"aa:bb:cc:dd:ee:02","rssi_before":-78,"rssi_after":-52,"ch":11,"ms":1450}
```

`ms` is the time without connection between the last sample on the old access point and the first on the new one. The reply has `events`. The module does not roam on its own while the link is good; the log shows what happens when it moves.

### `pcap` events: rate and channel

Since 0.3.0 each `pkt` event also has `ch` (primary channel) and `rate` (data rate in 500 kbit/s units). The app then writes radiotap (link type 127: flags, rate, channel, signal); events without `rate` (older firmware) become plain 802.11 (link type 105).

### Not in the firmware

The channel heatmap is the app repeating `survey`, so no new command. Classic Bluetooth (BR/EDR) inquiry is not offered: it needs the dual-mode controller and the Bluedroid host, while the module's BLE link runs on the much smaller NimBLE host (BLE only controller), so it would mean rewriting the BLE link.

## Planned

pcap with radiotap headers, BLE advertising capture.
