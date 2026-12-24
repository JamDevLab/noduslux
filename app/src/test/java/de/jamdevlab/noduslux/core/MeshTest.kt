package de.jamdevlab.noduslux.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// Robolectric only for the real org.json.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MeshTest {
    @Test fun buildsTreeAndFlagsWeakBackhaul() {
        val box = Mesh.parse(MeshFixture.JSON)!!
        assertEquals("fritz.box", box.name)
        assertEquals(MeshRole.MASTER, box.role)
        assertEquals(listOf("repeater-keller", "repeater-og", "nas"), box.children.map { it.name })
        val og = box.children[1]
        assertEquals(Band.GHZ_5, og.link!!.band)
        assertEquals(780_000L, og.link!!.rateKbit)
        assertTrue(og.warnings.isEmpty())
        assertEquals(listOf("tablet"), og.children.map { it.name })
        assertTrue(og.children[0].warnings.isEmpty())

        val keller = box.children[0]
        assertEquals(Band.GHZ_2_4, keller.link!!.band)
        assertEquals(listOf(MeshWarning.BACKHAUL_24, MeshWarning.BACKHAUL_SLOW, MeshWarning.SIGNAL_WEAK), keller.warnings)
        assertEquals(-80, keller.link!!.signalDbm)
        assertEquals(MeshRole.CLIENT, keller.children[0].role)
        assertEquals(listOf(MeshWarning.ON_WEAK_NODE), keller.children[0].warnings)
        // A LAN client of the box is not flagged.
        assertEquals("LAN", box.children[2].link!!.type)
        assertTrue(box.children[2].warnings.isEmpty())
    }

    @Test fun linkedSiblingsAppearOnlyOnce() {
        fun node(id: String, role: String, links: String) =
            """{"uid":"$id","device_name":"$id","mesh_role":"$role","node_interfaces":[{"uid":"i-$id","name":"LAN","node_links":[$links]}]}"""
        fun link(a: String, b: String) = """{"type":"LAN","node_interface_1_uid":"i-$a","node_interface_2_uid":"i-$b"}"""
        val box = Mesh.parse("""{"nodes":[${node("m", "master", link("m", "a") + "," + link("m", "b"))},${node("a", "slave", link("a", "b"))},${node("b", "slave", "")}]}""")!!
        assertEquals(listOf("a", "b"), box.children.map { it.name })
        assertTrue(box.children.all { it.children.isEmpty() })
    }

    @Test fun rcpiAndMissingMaster() {
        assertEquals(-60, Mesh.rcpiToDbm(100))
        assertNull(Mesh.rcpiToDbm(255))
        assertNull(Mesh.parse("""{"nodes":[{"uid":"n-1","mesh_role":"slave"}]}"""))
    }
}

/** Hand-written like the box's answer: interfaces carry their links, each link is listed on both ends. */
object MeshFixture {
    val JSON = """
    {"schema_version":"1.9","nodes":[
     {"uid":"n-1","device_name":"fritz.box","device_model":"FRITZ!Box 7590","mesh_role":"master","node_interfaces":[
       {"uid":"i-1a","name":"AP:5G:0","type":"WLAN","node_links":[
         {"uid":"l1","type":"WLAN","node_1_uid":"n-1","node_2_uid":"n-2","node_interface_1_uid":"i-1a","node_interface_2_uid":"i-2u",
          "cur_data_rate_rx":866000,"cur_data_rate_tx":780000,"max_data_rate_rx":1733000,"max_data_rate_tx":1733000,"rx_rcpi":160}]},
       {"uid":"i-1b","name":"AP:2G:0","type":"WLAN","node_links":[
         {"uid":"l2","type":"WLAN","node_1_uid":"n-1","node_2_uid":"n-3","node_interface_1_uid":"i-1b","node_interface_2_uid":"i-3u",
          "cur_data_rate_rx":72000,"cur_data_rate_tx":58000,"max_data_rate_rx":144000,"max_data_rate_tx":144000,"rx_rcpi":60}]},
       {"uid":"i-1c","name":"LAN:1","type":"LAN","node_links":[
         {"uid":"l3","type":"LAN","node_1_uid":"n-1","node_2_uid":"n-4","node_interface_1_uid":"i-1c","node_interface_2_uid":"i-4e",
          "cur_data_rate_rx":1000000,"cur_data_rate_tx":1000000,"max_data_rate_rx":1000000,"max_data_rate_tx":1000000}]}]},
     {"uid":"n-2","device_name":"repeater-og","device_model":"FRITZ!Repeater 6000","mesh_role":"slave","node_interfaces":[
       {"uid":"i-2u","name":"UPLINK:5G:0","type":"WLAN","node_links":[
         {"uid":"l1","type":"WLAN","node_1_uid":"n-1","node_2_uid":"n-2","node_interface_1_uid":"i-1a","node_interface_2_uid":"i-2u",
          "cur_data_rate_rx":866000,"cur_data_rate_tx":780000}]},
       {"uid":"i-2a","name":"AP:5G:0","type":"WLAN","node_links":[
         {"uid":"l4","type":"WLAN","node_1_uid":"n-2","node_2_uid":"n-5","node_interface_1_uid":"i-2a","node_interface_2_uid":"i-5w",
          "cur_data_rate_rx":433000,"cur_data_rate_tx":433000,"rx_rcpi":150}]}]},
     {"uid":"n-3","device_name":"repeater-keller","device_model":"FRITZ!Repeater 1200","mesh_role":"slave","node_interfaces":[
       {"uid":"i-3u","name":"UPLINK:2G:0","type":"WLAN","node_links":[
         {"uid":"l2","type":"WLAN","node_1_uid":"n-1","node_2_uid":"n-3","node_interface_1_uid":"i-1b","node_interface_2_uid":"i-3u",
          "cur_data_rate_rx":72000,"cur_data_rate_tx":58000}]},
       {"uid":"i-3a","name":"AP:2G:0","type":"WLAN","node_links":[
         {"uid":"l5","type":"WLAN","node_1_uid":"n-3","node_2_uid":"n-6","node_interface_1_uid":"i-3a","node_interface_2_uid":"i-6w",
          "cur_data_rate_rx":40000,"cur_data_rate_tx":30000,"rx_rcpi":90}]}]},
     {"uid":"n-4","device_name":"nas","mesh_role":"unknown","node_interfaces":[{"uid":"i-4e","name":"LAN","type":"LAN"}]},
     {"uid":"n-5","device_name":"tablet","mesh_role":"unknown","node_interfaces":[{"uid":"i-5w","name":"WLAN","type":"WLAN"}]},
     {"uid":"n-6","device_name":"drucker","mesh_role":"unknown","node_interfaces":[{"uid":"i-6w","name":"WLAN","type":"WLAN"}]}
    ]}
    """.trimIndent()
}
