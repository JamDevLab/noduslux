package de.jamdevlab.noduslux.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.down
import androidx.compose.ui.test.up
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.jamdevlab.noduslux.core.BleDevice
import de.jamdevlab.noduslux.ui.theme.NodusLuxTheme
import org.junit.Assert.assertEquals
import androidx.compose.ui.test.assertCountEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Reproduces "tapping the Quest shows the Govee strip": the list reorders between finger-down and finger-up. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "de-w384dp-h832dp-mdpi")
class BleTapTest {
    @get:Rule
    val compose = createComposeRule()

    private fun dev(address: String, name: String, rssi: Int) =
        BleDevice(address, name, rssi, null, null, true, System.currentTimeMillis())

    @Test
    fun tapGoesToTheRowThatWasPressed() {
        val govee = dev("A1", "GBK_H6199", -50)
        val quest = dev("B2", "Quest 3S", -60)
        val list = mutableStateOf(listOf(govee, quest))
        var selected: String? = null
        compose.setContent { NodusLuxTheme { DeviceList(list.value) { selected = it } } }
        compose.onNodeWithText("Quest 3S").performTouchInput { down(center) }
        // A new, stronger device arrives and every row moves down by one while the finger is still down.
        list.value = listOf(dev("C3", "Lamp", -40), govee, quest)
        compose.waitForIdle()
        compose.onNodeWithText("Quest 3S").performTouchInput { up() }
        compose.waitForIdle()
        // Either the Quest or nothing (the row moved away from the finger); never another device.
        assertEquals(true, selected == null || selected == "B2")
    }

    @Test
    fun plainTapSelectsThatDevice() {
        val list = listOf(dev("A1", "GBK_H6199", -50), dev("B2", "Quest 3S", -60))
        var selected: String? = null
        compose.setContent { NodusLuxTheme { DeviceList(list) { selected = it } } }
        compose.onNodeWithText("Quest 3S").performTouchInput { down(center); up() }
        assertEquals("B2", selected)
    }

    /** Before the fix the BleScreen dropped the chosen device from the list; DeviceList now shows and marks it. */
    @Test
    fun selectedDeviceStaysInListAndIsMarked() {
        val list = listOf(dev("A1", "GBK_H6199", -50), dev("B2", "Quest 3S", -60))
        compose.setContent { NodusLuxTheme { DeviceList(list, selected = "B2") {} } }
        compose.onNodeWithText("Quest 3S", useUnmergedTree = true).assertExists()
        compose.onAllNodes(androidx.compose.ui.test.isSelected()).assertCountEquals(1)
    }

    @Test
    fun radarRssiAveragesRecentSamples() {
        assertEquals(-60, radarRssi(dev("A1", "x", -60), listOf(-60, -60)))
        assertEquals(-63, radarRssi(dev("A1", "x", -80), listOf(-60, -60, -60, -60, -60)))
    }
}
