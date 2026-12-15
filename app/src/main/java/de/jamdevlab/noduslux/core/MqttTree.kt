package de.jamdevlab.noduslux.core

/** One received payload, already decoded for display (see [Mqtt.display]). */
data class MqttEntry(val text: String, val hex: Boolean, val retained: Boolean, val time: Long)

class MqttNode(val name: String, val path: String) {
    /** Messages received for this topic and everything below it. */
    var count = 0
        internal set
    /** Newest values of exactly this topic, newest first; empty for pure folder nodes. */
    var history: List<MqttEntry> = emptyList()
        internal set
    val last: MqttEntry? get() = history.firstOrNull()
    internal val children = HashMap<String, MqttNode>()
    val hasChildren: Boolean get() = children.isNotEmpty()
}

/** A visible line of the tree; [depth] 0 is the first topic level. */
data class MqttRow(val node: MqttNode, val depth: Int, val expanded: Boolean)

/**
 * Topics split at '/', filled one message at a time. Memory is bounded: at most [maxNodes] nodes
 * and [historySize] values per node; messages that would need more nodes are only counted in [dropped].
 */
class MqttTree(private val maxNodes: Int = MAX_NODES, private val historySize: Int = HISTORY) {
    private val root = MqttNode("", "")
    var nodeCount = 0
        private set
    var dropped = 0
        private set

    /** False when the message was not stored because the node limit is reached. */
    fun add(topic: String, entry: MqttEntry): Boolean {
        val parts = topic.split('/')
        // Count missing nodes first, so a rejected topic leaves no half-built branch behind.
        var probe: MqttNode? = root
        var missing = 0
        for (p in parts) { probe = probe?.children?.get(p); if (probe == null) missing++ }
        if (nodeCount + missing > maxNodes) { dropped++; return false }
        var node = root
        node.count++
        var path = ""
        for (p in parts) {
            path = if (path.isEmpty() && node === root) p else "$path/$p"
            node = node.children.getOrPut(p) { nodeCount++; MqttNode(p, path) }
            node.count++
        }
        node.history = (listOf(entry) + node.history).take(historySize)
        return true
    }

    /** Visible rows in order (folders and topics alphabetically); [expanded] holds the paths of open nodes. */
    fun rows(expanded: Set<String>): List<MqttRow> {
        val out = ArrayList<MqttRow>()
        fun walk(n: MqttNode, depth: Int) {
            n.children.values.sortedBy { it.name.lowercase() }.forEach { c ->
                val open = c.path in expanded && c.hasChildren
                out += MqttRow(c, depth, open)
                if (open) walk(c, depth + 1)
            }
        }
        walk(root, 0)
        return out
    }

    companion object {
        const val MAX_NODES = 2000
        const val HISTORY = 5
    }
}
