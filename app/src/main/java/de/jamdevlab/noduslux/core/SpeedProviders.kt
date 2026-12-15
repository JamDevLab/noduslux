package de.jamdevlab.noduslux.core

enum class SpeedKind { CLOUDFLARE, LIBRESPEED, FILE }

/**
 * A speed test server. [base] is the server root (CLOUDFLARE, LIBRESPEED: the backend folder) or the
 * complete file URL (FILE). The [id] is stored in the settings: never rename it.
 */
data class SpeedProvider(val id: String, val name: String, val kind: SpeedKind, val base: String) {
    /** Host shown to the user: the third party the test talks to. */
    val host: String get() = base.substringAfter("://").substringBefore('/')

    val hasUpload: Boolean get() = kind != SpeedKind.FILE

    /** About [bytes] bytes. LibreSpeed counts in whole MiB (min. 1), files have a fixed size. */
    fun downloadUrl(bytes: Int): String = when (kind) {
        SpeedKind.CLOUDFLARE -> "$base/__down?bytes=$bytes"
        SpeedKind.LIBRESPEED -> "$base/garbage.php?ckSize=${((bytes + MIB - 1) / MIB).coerceIn(1, 1024)}"
        SpeedKind.FILE -> base
    }

    fun uploadUrl(): String? = when (kind) {
        SpeedKind.CLOUDFLARE -> "$base/__up"
        SpeedKind.LIBRESPEED -> "$base/empty.php"
        SpeedKind.FILE -> null
    }

    /** Smallest possible answer for round trips; files have none, so the latency is a HEAD request. */
    fun latencyUrl(): String = when (kind) {
        SpeedKind.CLOUDFLARE -> "$base/__down?bytes=0"
        SpeedKind.LIBRESPEED -> "$base/empty.php"
        SpeedKind.FILE -> base
    }

    val latencyMethod: String get() = if (kind == SpeedKind.FILE) "HEAD" else "GET"

    private companion object { const val MIB = 1 shl 20 }
}

/** Public servers only, no keys. Verify a server before adding it: LibreSpeed servers come and go. */
object SpeedProviders {
    val ALL = listOf(
        SpeedProvider("cloudflare", "Cloudflare", SpeedKind.CLOUDFLARE, "https://speed.cloudflare.com"),
        SpeedProvider("ls_clouvider_fra", "Frankfurt (Clouvider)", SpeedKind.LIBRESPEED, "https://fra.speedtest.clouvider.net/backend"),
        SpeedProvider("ls_clouvider_ams", "Amsterdam (Clouvider)", SpeedKind.LIBRESPEED, "https://ams.speedtest.clouvider.net/backend"),
        SpeedProvider("ls_clouvider_nyc", "New York (Clouvider)", SpeedKind.LIBRESPEED, "https://nyc.speedtest.clouvider.net/backend"),
        SpeedProvider("ls_fsit_fra", "Frankfurt (FS IT-Systeme)", SpeedKind.LIBRESPEED, "https://speed.fs-it.systems/backend"),
        SpeedProvider("file_hetzner", "Hetzner", SpeedKind.FILE, "https://speed.hetzner.de/100MB.bin"),
        SpeedProvider("file_ovh", "OVH", SpeedKind.FILE, "https://proof.ovh.net/files/100Mb.dat"),
        SpeedProvider("file_tele2", "Tele2", SpeedKind.FILE, "https://speedtest.tele2.net/100MB.zip"),
    )
    val DEFAULT = ALL.first()

    /** Unknown ids (older or newer app versions) fall back to Cloudflare. */
    fun byId(id: String?): SpeedProvider = ALL.firstOrNull { it.id == id } ?: DEFAULT
}
