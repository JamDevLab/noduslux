package de.jamdevlab.noduslux.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.jamdevlab.noduslux.core.DigestSession
import de.jamdevlab.noduslux.core.Fritz
import de.jamdevlab.noduslux.core.FritzCall
import de.jamdevlab.noduslux.core.FritzHost
import de.jamdevlab.noduslux.core.Igd
import de.jamdevlab.noduslux.core.IgdInfo
import de.jamdevlab.noduslux.core.PortMapping
import de.jamdevlab.noduslux.core.RouterBlock
import de.jamdevlab.noduslux.core.Soap
import de.jamdevlab.noduslux.core.UpnpService
import de.jamdevlab.noduslux.core.isValidHost
import de.jamdevlab.noduslux.data.ProfileStore
import de.jamdevlab.noduslux.net.RouterNet
import de.jamdevlab.noduslux.net.SsdpSearch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.IOException

enum class FritzSection { DSL, WAN, HOSTS, WLAN, MESH, CALLS }

sealed interface FritzResult {
    data class Blocks(val blocks: List<RouterBlock>) : FritzResult
    data class Hosts(val hosts: List<FritzHost>) : FritzResult
    data class Calls(val calls: List<FritzCall>) : FritzResult
    /** [root] is null when the box reports no mesh master. */
    data class Mesh(val root: de.jamdevlab.noduslux.core.MeshEntry?) : FritzResult
    data class Failed(val code: String) : FritzResult
}

/**
 * FRITZ!Box over TR-064. User and password live only in this object and are wiped when the tool is left;
 * every section is read when the user taps it.
 */
class FritzController(scope: CoroutineScope, private val profiles: ProfileStore) : JobController(scope) {
    var host by mutableStateOf("")
    var user by mutableStateOf("")
    var password by mutableStateOf("")
    var results by mutableStateOf<Map<FritzSection, FritzResult>>(emptyMap())
        internal set
    var loading by mutableStateOf<FritzSection?>(null)
        private set
    /** Number of stored devices that got a name from the box; null before "apply names". */
    var applied by mutableStateOf<Int?>(null)
        internal set
    private var starting = false

    /** Leaving the tool: stop and forget password and the privacy-sensitive lists. A new load only cancels. */
    override fun stop() {
        super.stop()
        loading = null
        if (!starting) { password = ""; results = emptyMap(); applied = null }
    }

    fun hide(s: FritzSection) { results = results - s }

    fun load(s: FritzSection) {
        val target = host.trim()
        if (!isValidHost(target)) { error = "invalid_host"; return }
        if (password.isEmpty()) { error = "router_need_password"; return }
        val auth = DigestSession(user.trim(), password)
        starting = true
        begin {
            loading = s; results = results - s
            val r = try { run(s, "http://$target:${Fritz.PORT}", auth) } catch (e: IOException) { FritzResult.Failed(e.message ?: "io") }
            results = results + (s to r)
            loading = null
        }
        starting = false
    }

    private suspend fun run(s: FritzSection, base: String, auth: DigestSession): FritzResult {
        val services = Soap.services(RouterNet.get("$base/tr64desc.xml"))
        suspend fun act(type: String, action: String, args: List<Pair<String, String>> = emptyList()): Map<String, String> {
            val svc = Soap.find(services, type) ?: throw IOException("router_missing_service")
            return RouterNet.call(Soap.resolve(base, svc.controlUrl), svc.type, action, args, auth)
        }
        return when (s) {
            FritzSection.DSL -> {
                val info = act("WANDSLInterfaceConfig:1", "GetInfo")
                // Statistics are optional: some firmware only offers GetInfo.
                val stats = try { act("WANDSLInterfaceConfig:1", "GetStatisticsTotal") } catch (_: IOException) { null }
                FritzResult.Blocks(listOf(Fritz.dsl(info, stats)))
            }
            FritzSection.WAN -> {
                val conn = Igd.CONNECTION.firstOrNull { Soap.find(services, it) != null }?.removeSuffix(":2") ?: throw IOException("router_missing_service")
                FritzResult.Blocks(listOf(Fritz.wan(
                    act("WANCommonInterfaceConfig:1", "GetCommonLinkProperties"),
                    act("WANCommonInterfaceConfig:1", "GetTotalBytesSent"),
                    act("WANCommonInterfaceConfig:1", "GetTotalBytesReceived"),
                    act(conn, "GetExternalIPAddress"),
                    act(conn, "GetStatusInfo"),
                )))
            }
            FritzSection.HOSTS -> FritzResult.Hosts(hosts(base, auth, ::act))
            FritzSection.WLAN -> {
                val blocks = (1..3).mapNotNull { n ->
                    if (Soap.find(services, "WLANConfiguration:$n") == null) null
                    else Fritz.wlan(n, act("WLANConfiguration:$n", "GetInfo"), try { act("WLANConfiguration:$n", "GetTotalAssociations") } catch (_: IOException) { null })
                }
                if (blocks.isEmpty()) throw IOException("router_missing_service")
                FritzResult.Blocks(blocks)
            }
            FritzSection.MESH -> {
                val path = act("Hosts:1", "X_AVM-DE_GetMeshListPath")["NewX_AVM-DE_MeshListPath"] ?: throw IOException("router_missing_service")
                FritzResult.Mesh(try { de.jamdevlab.noduslux.core.Mesh.parse(RouterNet.get(Soap.resolve(base, path), auth)) } catch (_: org.json.JSONException) { throw IOException("router_mesh_parse") })
            }
            FritzSection.CALLS -> {
                val url = act("X_AVM-DE_OnTel:1", "GetCallList")["NewCallListURL"] ?: throw IOException("router_missing_service")
                // The list URL carries a session id, so no extra login is needed; max= limits the size.
                FritzResult.Calls(Fritz.calls(RouterNet.get("$url&max=${Fritz.MAX_CALLS}", auth)))
            }
        }
    }

    private suspend fun hosts(base: String, auth: DigestSession, act: suspend (String, String, List<Pair<String, String>>) -> Map<String, String>): List<FritzHost> {
        val path = try { act("Hosts:1", "X_AVM-DE_GetHostListPath", emptyList())["NewX_AVM-DE_HostListPath"] } catch (e: IOException) { if (e.message == "router_missing_service" || e.message == "router_auth") throw e else null }
        if (path != null) return Fritz.hostList(RouterNet.get(Soap.resolve(base, path), auth))
        val count = act("Hosts:1", "GetHostNumberOfEntries", emptyList())["NewHostNumberOfEntries"]?.toIntOrNull() ?: 0
        return (0 until minOf(count, MAX_HOSTS)).mapNotNull { Fritz.host(act("Hosts:1", "GetGenericHostEntry", listOf("NewIndex" to it.toString()))) }
    }

    /** Writes the names into the profile of the current network; only [networkKey] devices already stored are touched. */
    fun applyNames(networkKey: String?) {
        val hosts = (results[FritzSection.HOSTS] as? FritzResult.Hosts)?.hosts ?: return
        if (networkKey == null) { error = "no_network"; return }
        scope.launch(Dispatchers.IO) {
            try {
                val (list, n) = Fritz.applyNames(profiles.devices(networkKey), hosts)
                if (n > 0) profiles.save(networkKey, list)
                applied = n
            } catch (e: Exception) { error = "save_failed" }
        }
    }

    companion object { const val MAX_HOSTS = 100 }
}

/** UPnP-IGD of the gateway, read only: external address, status and the port mapping table. */
class IgdController(scope: CoroutineScope, private val search: SsdpSearch) : JobController(scope) {
    var info by mutableStateOf<IgdInfo?>(null)
        internal set
    /** True after a run found no gateway device. */
    var notFound by mutableStateOf(false)
        private set

    fun start(gateway: String?) {
        info = null; notFound = false
        begin {
            val replies = mutableListOf<Pair<String, String>>()
            search.search(Igd.TARGETS).collect { replies += it }
            val location = Igd.location(replies, gateway) ?: run { notFound = true; return@begin }
            val desc = RouterNet.get(location)
            info = IgdInfo(location, Soap.tag(desc, "friendlyName"), Soap.tag(desc, "manufacturer"), Soap.tag(desc, "modelName"))
            val services = Soap.services(desc)
            val svc: UpnpService = Igd.CONNECTION.firstNotNullOfOrNull { Soap.find(services, it) } ?: throw IOException("router_missing_service")
            val url = Soap.resolve(location, svc.controlUrl)
            info = info?.copy(serviceType = svc.type.substringAfter("service:"))
            RouterNet.call(url, svc.type, "GetExternalIPAddress")["NewExternalIPAddress"].let { info = info?.copy(externalIp = it) }
            RouterNet.call(url, svc.type, "GetStatusInfo").let { v -> info = info?.copy(status = v["NewConnectionStatus"], uptime = v["NewUptime"]?.toLongOrNull(), lastError = v["NewLastConnectionError"]) }
            val list = mutableListOf<PortMapping>()
            for (i in 0 until Igd.MAX_MAPPINGS) {
                // 713 (index out of range) ends the table; 714 is what some boxes answer instead.
                val v = try { RouterNet.call(url, svc.type, "GetGenericPortMappingEntry", listOf("NewPortMappingIndex" to i.toString())) }
                catch (e: IOException) { if (e.message == "router_fault_713" || e.message == "router_fault_714") break else throw e }
                list += Igd.mapping(v)
                info = info?.copy(mappings = list.toList())
            }
            info = info?.copy(mappingsDone = true)
        }
    }
}
