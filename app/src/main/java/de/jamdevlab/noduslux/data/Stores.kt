package de.jamdevlab.noduslux.data

import android.content.Context
import androidx.core.content.edit
import de.jamdevlab.noduslux.core.KnownDevice
import de.jamdevlab.noduslux.core.Tile
import de.jamdevlab.noduslux.core.TileConfig
import de.jamdevlab.noduslux.core.WolTarget
import de.jamdevlab.noduslux.core.WolTargets
import de.jamdevlab.noduslux.ui.theme.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Settings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val tiles: List<Tile> = TileConfig.DEFAULT,
    val speedProvider: String = "cloudflare",
    val showKnownDevices: Boolean = true,
    /** Set once an ESP32 module connected; only then the home screen shows the module card. */
    val moduleSeen: Boolean = false,
)

/** App settings in SharedPreferences. Keys are stored on devices: never rename them. */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(load())
    val settings: StateFlow<Settings> = state.asStateFlow()

    private fun load() = Settings(
        themeMode = ThemeMode.entries.firstOrNull { it.name == prefs.getString("theme_mode", null) } ?: ThemeMode.SYSTEM,
        dynamicColor = prefs.getBoolean("dynamic_color", false),
        tiles = TileConfig.decode(prefs.getString("tiles", null)),
        speedProvider = prefs.getString("speed_provider", null) ?: "cloudflare",
        showKnownDevices = prefs.getBoolean("show_known_devices", true),
        moduleSeen = prefs.getBoolean("module_seen", false),
    )

    fun update(change: (Settings) -> Settings) {
        val new = change(state.value)
        prefs.edit {
            putString("theme_mode", new.themeMode.name)
            putBoolean("dynamic_color", new.dynamicColor)
            putString("tiles", TileConfig.encode(new.tiles))
            putString("speed_provider", new.speedProvider)
            putBoolean("show_known_devices", new.showKnownDevices)
            putBoolean("module_seen", new.moduleSeen)
        }
        state.value = new
    }
}

/**
 * Devices per network in one JSON file. Written atomically (temp file + rename),
 * so a crash during a save never loses the existing profiles.
 */
class ProfileStore(context: Context) {
    private val file = File(context.filesDir, "profiles.json")

    @Synchronized
    fun devices(networkKey: String): List<KnownDevice> {
        val arr = readAll().optJSONObject(networkKey)?.optJSONArray("devices") ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            KnownDevice(
                ip = o.getString("ip"),
                name = o.optString("name").takeIf { o.has("name") && it.isNotEmpty() },
                firstSeen = o.getLong("firstSeen"),
                lastSeen = o.getLong("lastSeen"),
                openPorts = o.optJSONArray("ports")?.let { p -> (0 until p.length()).map(p::getInt) }.orEmpty(),
                userName = o.optString("userName").takeIf { it.isNotEmpty() },
                mac = o.optString("mac").takeIf { it.isNotEmpty() },
                kind = o.optString("kind").takeIf { it.isNotEmpty() },
                kindOverride = o.optString("kindOverride").takeIf { it.isNotEmpty() },
                note = o.optString("note").takeIf { it.isNotEmpty() },
            )
        }
    }

    @Synchronized
    fun save(networkKey: String, devices: List<KnownDevice>) {
        val all = readAll()
        all.put(networkKey, JSONObject().put("devices", JSONArray().apply {
            devices.forEach { d ->
                put(JSONObject()
                    .put("ip", d.ip)
                    .apply {
                        // Optional keys: old versions ignore them, old files without them still load.
                        d.name?.let { put("name", it) }
                        d.userName?.let { put("userName", it) }
                        d.mac?.let { put("mac", it) }
                        d.kind?.let { put("kind", it) }
                        d.kindOverride?.let { put("kindOverride", it) }
                        d.note?.let { put("note", it) }
                    }
                    .put("firstSeen", d.firstSeen)
                    .put("lastSeen", d.lastSeen)
                    .put("ports", JSONArray(d.openPorts)))
            }
        }))
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(all.toString())
        if (!tmp.renameTo(file)) error("Could not save device profiles")
    }

    @Synchronized
    fun forget(networkKey: String) {
        val all = readAll()
        if (all.remove(networkKey) != null) {
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(all.toString())
            tmp.renameTo(file)
        }
    }

    private fun readAll(): JSONObject {
        if (!file.exists()) return JSONObject()
        return runCatching { JSONObject(file.readText()) }.getOrElse {
            // Keep the unreadable file for inspection instead of overwriting it on the next save.
            file.renameTo(File(file.parentFile, "${file.name}.bad"))
            JSONObject()
        }
    }
}

/** Saved Wake-on-LAN targets in `wol.json`, written atomically like [ProfileStore]. */
class WolStore(context: Context) {
    private val file = File(context.filesDir, "wol.json")

    @Synchronized
    fun load(): List<WolTarget> = if (file.exists()) WolTargets.decode(runCatching { file.readText() }.getOrNull()) else emptyList()

    /** False when the file could not be written. */
    @Synchronized
    fun save(list: List<WolTarget>): Boolean {
        val tmp = File(file.parentFile, "${file.name}.tmp")
        return runCatching { tmp.writeText(WolTargets.encode(list)); tmp.renameTo(file) }.getOrDefault(false)
    }
}
