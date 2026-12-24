package de.jamdevlab.noduslux.core

import org.json.JSONArray
import org.json.JSONObject

enum class MeshRole { MASTER, SLAVE, CLIENT }

/** Why a node or client is worth a look; the UI shows each as a sentence, never only as a color. */
enum class MeshWarning { BACKHAUL_24, BACKHAUL_SLOW, SIGNAL_WEAK, ON_WEAK_NODE }

/** The link to the parent. Rates in kbit/s as the box reports them; [signalDbm] only for WLAN links with an RCPI. */
data class MeshLink(
    val type: String, val band: Band?, val rxKbit: Long?, val txKbit: Long?, val maxRxKbit: Long?, val maxTxKbit: Long?, val signalDbm: Int?,
) {
    val isWlan get() = type.equals("WLAN", ignoreCase = true)
    /** The slower direction, the one that limits the link. */
    val rateKbit get() = listOfNotNull(rxKbit, txKbit).filter { it > 0 }.minOrNull()
}

data class MeshEntry(
    val name: String, val model: String?, val role: MeshRole, val link: MeshLink?,
    val warnings: List<MeshWarning>, val children: List<MeshEntry>,
)

/** Reads the mesh topology JSON behind TR-064 X_AVM-DE_GetMeshListPath into a tree: box, repeaters, clients. */
object Mesh {
    /** Below this a WLAN backhaul is called slow (kbit/s). */
    const val SLOW_BACKHAUL_KBIT = 100_000L
    const val MAX_NODES = 200

    private fun JSONObject.longOrNull(k: String) = if (has(k) && !isNull(k)) optLong(k, -1).takeIf { it >= 0 } else null

    private fun bandOf(name: String): Band? = Regex("(?i)(?:^|[:_ -])(2|5|6)G").find(name)?.let {
        when (it.groupValues[1]) { "2" -> Band.GHZ_2_4; "5" -> Band.GHZ_5; else -> Band.GHZ_6 }
    }

    /** RCPI (0..220 in half dB steps from -110 dBm) to dBm; 255 and 0 mean "unknown". */
    fun rcpiToDbm(rcpi: Long?): Int? = rcpi?.takeIf { it in 1..220 }?.let { (it / 2 - 110).toInt() }

    private fun JSONArray?.objects(): List<JSONObject> = this?.let { a -> (0 until minOf(a.length(), MAX_NODES * 4)).mapNotNull { a.optJSONObject(it) } }.orEmpty()

    /** The tree rooted at the master, or null when the JSON has no master node. Throws org.json.JSONException on broken JSON. */
    fun parse(json: String): MeshEntry? {
        val nodes = JSONObject(json).optJSONArray("nodes").objects().take(MAX_NODES)
        val byUid = nodes.associateBy { it.optString("uid") }
        // Interface uid to its node and band, so a link can be put on the right nodes.
        val ifaceNode = HashMap<String, String>()
        val ifaceBand = HashMap<String, Band?>()
        val links = ArrayList<JSONObject>()
        nodes.forEach { n ->
            n.optJSONArray("node_interfaces").objects().forEach { i ->
                val uid = i.optString("uid")
                ifaceNode[uid] = n.optString("uid")
                ifaceBand[uid] = bandOf(i.optString("name"))
                links += i.optJSONArray("node_links").objects()
            }
        }
        val master = nodes.firstOrNull { it.optString("mesh_role") == "master" } ?: return null
        val seen = HashSet<String>()

        fun link(l: JSONObject): MeshLink {
            val band = bandOf(l.optString("band")) ?: ifaceBand[l.optString("node_interface_1_uid")] ?: ifaceBand[l.optString("node_interface_2_uid")]
            return MeshLink(
                l.optString("type").ifBlank { "?" }, band, l.longOrNull("cur_data_rate_rx"), l.longOrNull("cur_data_rate_tx"),
                l.longOrNull("max_data_rate_rx"), l.longOrNull("max_data_rate_tx"), rcpiToDbm(listOfNotNull(l.longOrNull("rx_rcpi"), l.longOrNull("tx_rcpi")).maxOrNull()),
            )
        }

        fun build(uid: String, via: JSONObject?, parentWeak: Boolean): MeshEntry {
            val n = byUid.getValue(uid)
            seen += uid
            val role = when (n.optString("mesh_role")) { "master" -> MeshRole.MASTER; "slave" -> MeshRole.SLAVE; else -> MeshRole.CLIENT }
            val lk = via?.let(::link)
            val warnings = buildList {
                if (lk != null && lk.isWlan && role == MeshRole.SLAVE && lk.band == Band.GHZ_2_4) add(MeshWarning.BACKHAUL_24)
                if (lk != null && lk.isWlan && role == MeshRole.SLAVE && (lk.rateKbit ?: Long.MAX_VALUE) < SLOW_BACKHAUL_KBIT) add(MeshWarning.BACKHAUL_SLOW)
                if (lk?.signalDbm != null && QualityScale.wifiRssi(lk.signalDbm) == Quality.POOR) add(MeshWarning.SIGNAL_WEAK)
                if (role == MeshRole.CLIENT && parentWeak) add(MeshWarning.ON_WEAK_NODE)
            }
            // A client on a repeater with a weak backhaul inherits the problem, one level only (clients have no children).
            val weak = role == MeshRole.SLAVE && warnings.any { it != MeshWarning.ON_WEAK_NODE }
            val children = links.mapNotNull { l ->
                val a = ifaceNode[l.optString("node_interface_1_uid")] ?: l.optString("node_1_uid")
                val b = ifaceNode[l.optString("node_interface_2_uid")] ?: l.optString("node_2_uid")
                val other = if (a == uid) b else if (b == uid) a else return@mapNotNull null
                if (other in seen || other !in byUid) null else other to l
            }.distinctBy { it.first }.onEach { seen += it.first } // siblings can be linked with each other too
                .map { (c, l) -> build(c, l, weak) }
                .sortedWith(compareBy({ it.role != MeshRole.SLAVE }, { it.name.lowercase() }))
            val name = n.optString("device_name").ifBlank { n.optString("device_friendly_name") }.ifBlank { uid }
            return MeshEntry(name, n.optString("device_model").takeIf { it.isNotBlank() }, role, lk, warnings, children)
        }
        return build(master.optString("uid"), null, false)
    }
}
