# Design: color scheme

One scheme generated from the seed petrol `#0F766E` with Google's material-color-utilities (variant Tonal Spot, the same as the Material Theme Builder). The generated values live in `app/src/main/java/de/jamdevlab/noduslux/ui/theme/Color.kt`; components only use roles, never hex values. Every text/background pair reaches at least 4.5:1.

| Role | Light | Dark | Used for |
|---|---|---|---|
| `primary` | `#006A63` | `#81D5CB` | Main actions, OK / good |
| `primaryContainer` | `#9DF2E7` | `#00504A` | Selected chips, tonal buttons |
| `secondaryContainer` | `#CCE8E4` | `#324B48` | Navigation indicator, filter chips |
| `tertiary` | `#47617A` | `#AEC9E6` | Selected / marked, used sparingly |
| `warning` | `#895100` | `#FFB86D` | Warning, fair, new (extended role) |
| `error` | `#BA1A1A` | `#FFB4AB` | Error, poor, leak |
| `outline` | `#6F7977` | `#899391` | Offline, no data |
| `surface` | `#F4FBF8` | `#0E1514` | Screen background |
| `surfaceContainer` | `#E9EFED` | `#1A2120` | Cards |
| `heroContainer` | `#00504A` | `#00504A` | Large status cards (extended role, primary tone 30, same in light and dark) |

Rules:

- Status is never shown by color alone: always with an icon or text.
- One scale good / fair / poor / unknown (`core/Quality.kt`) for signal, latency, packet loss and channel utilization: primary / warning / error / outline.
- Charts with many series: the selected one in primary, the rest in grey (outlineVariant to outline). No rainbow colors.
- Tool groups are told apart by icons, not colors.
- Light and dark follow the system, with a manual switch. No pure black in dark mode.
- Material You is an opt-in setting; presets Petrol (default), Blue, Violet and Orange are planned, no free color picker.
- Android 14 contrast levels (medium, high) are planned.
- Launcher icon: petrol with a white node mark, plus a monochrome layer for themed icons. Splash: app background with the icon.
