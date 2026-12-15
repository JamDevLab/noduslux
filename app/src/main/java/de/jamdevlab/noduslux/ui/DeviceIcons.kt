package de.jamdevlab.noduslux.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import de.jamdevlab.noduslux.R
import de.jamdevlab.noduslux.core.DeviceType

/** One outline icon per [DeviceType], same style as [NodusIcons]. */
object DeviceIcons {
    private val Router = NodusIcons.outline("router", "M3 14h18v6H3zM7 17h.01M11 17h.01M8 14L6 6M16 14l2-8")
    private val Phone = NodusIcons.outline("phone", "M8 3h8a1 1 0 0 1 1 1v16a1 1 0 0 1-1 1H8a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1zM11 18h2")
    private val Tablet = NodusIcons.outline("tablet", "M5 3h14v18H5zM11 18h2")
    private val Computer = NodusIcons.outline("computer", "M3 4h18v12H3zM8 20h8M12 16v4")
    private val Laptop = NodusIcons.outline("laptop", "M5 6h14v9H5zM2 19h20M2 19l3-4M22 19l-3-4")
    private val Tv = NodusIcons.outline("tv", "M3 8h18v11H3zM8 3l4 5 4-5")
    private val Speaker = NodusIcons.outline("speaker", "M7 3h10v18H7zM12 7h.01M9 15a3 3 0 1 0 6 0a3 3 0 1 0-6 0")
    private val Printer = NodusIcons.outline("printer", "M7 8V3h10v5M7 17H4v-7h16v7h-3M7 14h10v7H7z")
    private val Camera = NodusIcons.outline("camera", "M3 8h12v8H3zM15 11l6-3v8l-6-3")
    private val Nas = NodusIcons.outline("nas", "M4 4h16v6H4zM4 14h16v6H4zM8 7h.01M8 17h.01")
    private val Console = NodusIcons.outline("console", "M7 8h10a4 4 0 0 1 4 4v1a3 3 0 0 1-5 2l-1-1H9l-1 1a3 3 0 0 1-5-2v-1a4 4 0 0 1 4-4zM8 10v3M6.5 11.5h3M16 11h.01M18 13h.01")
    private val Iot = NodusIcons.outline("iot", "M9 18h6M10 21h4M8.5 14.5A6 6 0 1 1 15.5 14.5c-.8.8-1 1.8-1 3.5h-5c0-1.7-.2-2.7-1-3.5z")
    private val Vr = NodusIcons.outline("vr", "M2 8h20v8h-5l-2-3H9l-2 3H2z")
    private val Watch = NodusIcons.outline("watch", "M8 7V3h8v4M8 17v4h8v-4M7 7h10v10H7zM12 10v2l1.5 1")
    private val Unknown = NodusIcons.outline("unknown", "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18M9.5 9.5a2.5 2.5 0 1 1 3.5 2.3c-.6.3-1 .8-1 1.5M12 17h.01")

    fun of(type: DeviceType): ImageVector = when (type) {
        DeviceType.ROUTER -> Router
        DeviceType.PHONE -> Phone
        DeviceType.TABLET -> Tablet
        DeviceType.COMPUTER -> Computer
        DeviceType.LAPTOP -> Laptop
        DeviceType.TV -> Tv
        DeviceType.SPEAKER -> Speaker
        DeviceType.PRINTER -> Printer
        DeviceType.CAMERA -> Camera
        DeviceType.NAS -> Nas
        DeviceType.CONSOLE -> Console
        DeviceType.IOT -> Iot
        DeviceType.VR -> Vr
        DeviceType.WATCH -> Watch
        DeviceType.UNKNOWN -> Unknown
    }
}

@Composable
fun DeviceType.label(): String = stringResource(
    when (this) {
        DeviceType.ROUTER -> R.string.type_router
        DeviceType.PHONE -> R.string.type_phone
        DeviceType.TABLET -> R.string.type_tablet
        DeviceType.COMPUTER -> R.string.type_computer
        DeviceType.LAPTOP -> R.string.type_laptop
        DeviceType.TV -> R.string.type_tv
        DeviceType.SPEAKER -> R.string.type_speaker
        DeviceType.PRINTER -> R.string.type_printer
        DeviceType.CAMERA -> R.string.type_camera
        DeviceType.NAS -> R.string.type_nas
        DeviceType.CONSOLE -> R.string.type_console
        DeviceType.IOT -> R.string.type_iot
        DeviceType.VR -> R.string.type_vr
        DeviceType.WATCH -> R.string.type_watch
        DeviceType.UNKNOWN -> R.string.type_unknown
    },
)
