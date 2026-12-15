package de.jamdevlab.noduslux.core

/** What kind of device a LAN host probably is. [key] is stored in profiles.json: never rename. */
enum class DeviceType(val key: String) {
    ROUTER("router"), PHONE("phone"), TABLET("tablet"), COMPUTER("computer"), LAPTOP("laptop"), TV("tv"),
    SPEAKER("speaker"), PRINTER("printer"), CAMERA("camera"), NAS("nas"), CONSOLE("console"),
    IOT("iot"), VR("vr"), WATCH("watch"), UNKNOWN("unknown");

    companion object { fun fromKey(key: String?): DeviceType? = entries.firstOrNull { it.key == key } }
}

/** Everything the heuristic may look at; any part can be empty. Service types are like "_ipp._tcp". */
data class DeviceEvidence(
    val name: String? = null,
    val vendor: String? = null,
    val mdnsTypes: List<String> = emptyList(),
    /** UPnP device types and the friendly/model/manufacturer text. */
    val ssdpTypes: List<String> = emptyList(),
    val ssdpText: String? = null,
    val ports: List<Int> = emptyList(),
    val isGateway: Boolean = false,
    val isSelf: Boolean = false,
)

object DeviceTypes {
    /** A guess, strongest evidence first: the gateway, then names and vendors, services, then open ports. */
    fun guess(e: DeviceEvidence): DeviceType {
        if (e.isGateway || e.ssdpTypes.any { "InternetGatewayDevice" in it }) return DeviceType.ROUTER
        if (e.isSelf) return DeviceType.PHONE
        val text = listOfNotNull(e.name, e.vendor, e.ssdpText).joinToString(" ").lowercase()
        fun has(vararg words: String) = words.any { it in text }
        fun mdns(vararg types: String) = e.mdnsTypes.any { t -> types.any { t.startsWith(it) } }
        fun port(vararg p: Int) = p.any { it in e.ports }
        fun upnp(word: String) = e.ssdpTypes.any { word in it }

        return when {
            has("quest", "oculus") -> DeviceType.VR
            has("watch", "fitbit") -> DeviceType.WATCH
            has("playstation", "ps4", "ps5", "xbox", "nintendo") -> DeviceType.CONSOLE
            mdns("_ipp", "_printer", "_pdl-datastream", "_scanner") || upnp("Printer") || port(9100, 631, 515) ||
                has("printer", "laserjet", "officejet", "epson", "brother", "lexmark", "kyocera", "ricoh", "xerox") -> DeviceType.PRINTER
            has("camera", "hikvision", "dahua", "reolink", "wyze", "arlo", "axis comm") || mdns("_rtsp") || port(554) -> DeviceType.CAMERA
            has("sonos", "echo", "homepod", "bose", "nest audio", "nest mini", "google home") -> DeviceType.SPEAKER
            has("chromecast", "roku", "bravia", "webos", "vizio", "apple tv", "appletv", "fire tv", "firetv", " tv", "tv ") || upnp("MediaRenderer") && !mdns("_raop") -> DeviceType.TV
            mdns("_googlecast", "_airplay") -> DeviceType.TV
            mdns("_raop", "_spotify-connect") -> DeviceType.SPEAKER
            has("synology", "qnap", "diskstation") || Regex("\\bnas\\b").containsMatchIn(text) || mdns("_afpovertcp", "_nfs") || port(548, 5001, 32400) -> DeviceType.NAS
            mdns("_hap", "_homekit", "_hue") || has("shelly", "tasmota", "espressif", "tuya", "signify", "philips lighting", "ikea", "esp-", "esp32", "esp8266") || port(1883, 8123) -> DeviceType.IOT
            has("ipad", "tablet", "galaxy tab", "-tab") -> DeviceType.TABLET
            has("laptop", "notebook", "macbook", "thinkpad", "latitude", "xps") -> DeviceType.LAPTOP
            has("iphone", "android", "galaxy", "pixel", "oneplus", "xiaomi", "redmi", "huawei", "oppo", "realme") || port(62078) -> DeviceType.PHONE
            has("desktop", "imac", "mac mini", "mac-mini", "-pc", "pc-") || mdns("_workstation", "_smb", "_sftp-ssh") || port(445, 3389, 139) -> DeviceType.COMPUTER
            port(22) -> DeviceType.NAS
            else -> DeviceType.UNKNOWN
        }
    }
}
