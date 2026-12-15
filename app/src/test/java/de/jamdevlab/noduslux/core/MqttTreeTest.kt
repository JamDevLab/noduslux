package de.jamdevlab.noduslux.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MqttTreeTest {
    private fun e(text: String, t: Long = 0, retained: Boolean = false) = MqttEntry(text, false, retained, t)
    private fun MqttTree.names(open: Set<String>) = rows(open).map { "${it.depth}:${it.node.path}:${it.node.count}" }

    @Test fun countsSubtreeAndSortsRows() {
        val t = MqttTree()
        t.add("home/b/temp", e("1")); t.add("home/a/temp", e("2")); t.add("home/a/hum", e("3"))
        assertEquals(listOf("0:home:3"), t.names(emptySet()))
        assertEquals(listOf("0:home:3", "1:home/a:2", "1:home/b:1"), t.names(setOf("home")))
        assertEquals(listOf("0:home:3", "1:home/a:2", "2:home/a/hum:1", "2:home/a/temp:1", "1:home/b:1"), t.names(setOf("home", "home/a")))
    }

    @Test fun keepsNewestValuesPerLeaf() {
        val t = MqttTree(historySize = 3)
        (1..5).forEach { t.add("a/b", e("v$it", it.toLong(), retained = it == 5)) }
        val leaf = t.rows(setOf("a")).last().node
        assertEquals(listOf("v5", "v4", "v3"), leaf.history.map { it.text })
        assertTrue(leaf.last!!.retained)
        assertEquals(5, leaf.count)
    }

    @Test fun expandedStateSurvivesNewMessages() {
        val t = MqttTree()
        val open = setOf("a")
        t.add("a/x", e("1"))
        val before = t.rows(open).map { it.node.path }
        t.add("a/x", e("2")); t.add("a/y", e("3")); t.add("b", e("4"))
        val after = t.rows(open).map { it.node.path }
        assertEquals(listOf("a", "a/x"), before)
        assertEquals(listOf("a", "a/x", "a/y", "b"), after)
    }

    @Test fun nodeLimitDropsNewTopicsButKeepsUpdatingKnownOnes() {
        val t = MqttTree(maxNodes = 3)
        assertTrue(t.add("a/b", e("1")))          // 2 nodes
        assertFalse(t.add("c/d/e", e("2")))       // would need 3 more
        assertEquals(2, t.nodeCount)              // no half-built branch
        assertTrue(t.add("c", e("3")))            // 3 nodes
        assertFalse(t.add("a/z", e("4")))
        assertTrue(t.add("a/b", e("5")))          // known topic still updates
        assertEquals(2, t.dropped)
        assertEquals("5", t.rows(setOf("a")).first { it.node.path == "a/b" }.node.last!!.text)
    }

    @Test fun folderAndValueNodeAndLeadingSlash() {
        val t = MqttTree()
        t.add("a", e("own")); t.add("a/b", e("child")); t.add("/x", e("slash"))
        val rows = t.rows(setOf("a", ""))
        assertEquals("own", rows.first { it.node.path == "a" }.node.last!!.text)
        assertTrue(rows.first { it.node.path == "a" }.node.hasChildren)
        assertTrue(rows.any { it.node.path == "/x" && it.node.name == "x" && it.depth == 1 })
    }
}
