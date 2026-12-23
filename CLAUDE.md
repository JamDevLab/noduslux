# NodusLux

Network diagnostics toolkit for Android, optionally extended by an ESP32 module over USB-C or BLE.

## Commands

```bash
./gradlew --offline testDebugUnitTest      # run before reporting anything as done
./gradlew --offline assembleDebug lintDebug
./gradlew --offline assembleDev                    # test APK: minified like release, id de.jamdevlab.noduslux.dev, installs next to it
./gradlew --offline recordRoborazziDebug -Pscreenshots --tests '*ScreensTest*'   # screens to app/build/screens/
node tools/make-social.mjs                  # regenerate docs/social-preview.png

# Firmware: ESP-IDF lives in .tools/ (gitignored); after a firmware change copy the build into the app
export IDF_TOOLS_PATH=$PWD/.tools/espressif && . .tools/esp-idf/export.sh && (cd firmware && idf.py build)
tools/copy-firmware.sh                      # firmware/build -> app/src/main/assets/firmware (+ flash.json)
```

## Structure

- `app/src/main/java/de/jamdevlab/noduslux/core/`: pure logic, no Android imports, every function tested (`app/src/test/`).
- `app/src/main/java/de/jamdevlab/noduslux/net/`: Android network access (`NetworkSource` for the home card, `Probes` for ping, TCP, DNS, WoL, subnet scan).
- `app/src/main/java/de/jamdevlab/noduslux/data/`: settings (SharedPreferences) and device profiles per network (`profiles.json`, atomic writes).
- `app/src/main/java/de/jamdevlab/noduslux/ui/`: Compose screens. `AppViewModel` holds the back stack and one controller per tool; leaving a tool stops it.
- `app/src/main/java/de/jamdevlab/noduslux/ui/theme/`: the only place for design values. `Color.kt` is generated from seed `#0F766E` (see `docs/design.md`); `Theme.kt` adds the extended roles `warning*` and `heroContainer`.
- `firmware/`, `protocol/`: ESP32 firmware and the shared app/ESP32 message format (planned).
- Concept and mockups: local `PLAN.md` (gitignored).

## Must not break

- Package ID `de.jamdevlab.noduslux`: changing it makes updates impossible.
- `ToolId.key`, the SharedPreferences keys and the `profiles.json` format: stored on devices.
- Protocol messages between app and firmware: old firmware must stay detectable so the app can offer an update.
- The partition table (`firmware/partitions.csv`): devices flashed with it keep it until they are flashed over USB again.

## Domain rules

- Diagnosis only: no background services, no automation, nothing runs without a user action. Leaving a tool stops it; only device and port scans (user-started, they end by themselves) keep running on other screens.
- Android limits: no raw ICMP (use the system `ping`), no ARP table or foreign MAC addresses since Android 10, SSID and cell info need location permission, Wi-Fi scans are throttled (4 per 2 minutes).
- Colors: semantic roles only, never hex in components. Status is never shown by color alone. One good/fair/poor scale (`core/Quality.kt`) for signal, latency, loss and utilization.

## Project decisions

- Light/dark follow the system (with a manual switch) instead of dark by default, no black/AMOLED style: dark surfaces stay tonal (user decision, Material guidance).
- Fixed brand scheme by default, Material You opt-in, also against the android-design-guidelines skill rule R1.11 (user decision).
- Design skills: `android-design-guidelines` (ehmo/platform-design-skills) and `material-design-3-ui` (skydashnet) in `.claude/skills/` instead of `material-3`; both reviewed before copying, see their `SOURCE.md`.
- No Navigation Compose or Room: not in the offline Gradle cache, and a back stack list plus one JSON file are enough for now.
- minSdk 29 (Android 10): the network APIs the app needs changed there; older devices are not worth the extra code paths.
