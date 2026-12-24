package de.jamdevlab.noduslux.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.jamdevlab.noduslux.R
import de.jamdevlab.noduslux.core.ModuleInfo
import de.jamdevlab.noduslux.core.ModuleProtocol
import de.jamdevlab.noduslux.core.ModuleState
import de.jamdevlab.noduslux.core.Quality
import de.jamdevlab.noduslux.core.ToolId
import de.jamdevlab.noduslux.core.ModuleTools
import de.jamdevlab.noduslux.net.EspFlasher
import de.jamdevlab.noduslux.net.LinkKind
import de.jamdevlab.noduslux.ui.theme.NodusLux
import de.jamdevlab.noduslux.ui.theme.Spacing
import kotlinx.coroutines.launch

@Composable
private fun moduleError(code: String): String = when (code) {
    "usb_none" -> stringResource(R.string.module_err_usb_none)
    "usb_denied" -> stringResource(R.string.module_err_usb_denied)
    "ble_none" -> stringResource(R.string.module_err_ble_none)
    "ble_connect" -> stringResource(R.string.module_err_ble_connect)
    "ble_pair" -> stringResource(R.string.module_err_ble_pair)
    "no_hello" -> stringResource(R.string.module_err_no_hello)
    "link_lost", "closed" -> stringResource(R.string.module_err_link_lost)
    "busy" -> stringResource(R.string.module_err_busy)
    "bad_args" -> stringResource(R.string.module_err_bad_args)
    "flash_no_sync" -> stringResource(R.string.module_err_flash_sync)
    "usb_lost" -> stringResource(R.string.module_err_usb_lost)
    "flash_verify" -> stringResource(R.string.module_err_flash_verify)
    "not_joined" -> stringResource(R.string.module_err_not_joined)
    "not_found" -> stringResource(R.string.module_err_not_found)
    "auth_failed" -> stringResource(R.string.module_err_auth)
    "bad_image" -> stringResource(R.string.module_err_bad_image)
    "invalid_image" -> stringResource(R.string.module_err_invalid_image)
    else -> stringResource(R.string.module_err_other, code)
}

@Composable
fun ModuleScreen(c: ModuleController, onBack: (() -> Unit)?) {
    val info = c.info
    val page = if (info == null) ModulePage.OVERVIEW else c.page
    // Back from a sub page goes to the overview; only the overview leaves the module (and stops it).
    BackHandler(enabled = page != ModulePage.OVERVIEW) { c.page = ModulePage.OVERVIEW }
    ToolScaffold(stringResource(page.title), if (page == ModulePage.OVERVIEW) onBack else ({ c.page = ModulePage.OVERVIEW })) {
        var confirm by remember { mutableStateOf(false) }
        if (confirm) c.bundle?.let { b ->
            AlertDialog(
                onDismissRequest = { confirm = false },
                title = { Text(stringResource(R.string.module_flash_title)) },
                text = { Text(stringResource(R.string.module_flash_confirm, b.version)) },
                confirmButton = { TextButton(onClick = { confirm = false; c.flash() }) { Text(stringResource(R.string.module_flash_yes)) } },
                dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } },
            )
        }
        c.flashedVersion?.let { QualityLabel(Quality.GOOD, stringResource(R.string.module_flash_done, it)) }
        if (c.flashedCustom) QualityLabel(Quality.FAIR, stringResource(R.string.module_custom_done))
        if (c.flashStep != null) FlashCard(c)
        else if (info == null) ConnectCard(c) { confirm = true } else when (page) {
            ModulePage.OVERVIEW -> {
                ModuleCard(c, info) { confirm = true }
                PageList(c, info)
            }
            ModulePage.WLAN -> {
                SurveyCard(c)
                NetsCard(c)
                HeatCard(c, c.extras)
                if ("pcap" in info.caps) CaptureCard(c, c.extras)
                if ("wlog" in info.caps) WlogCard(c, c.extras)
            }
            ModulePage.NETWORK -> {
                if ("join" in info.caps) JoinCard(c, c.extras)
                if ("dhcp" in info.caps && c.extras.joined != null) DhcpCard(c, c.extras)
                if ("wol" in info.caps && c.extras.joined != null) WolCard(c, c.extras)
            }
            ModulePage.PROBE -> {
                if ("join" !in info.caps) Text(stringResource(R.string.module_probe_join), style = MaterialTheme.typography.bodyMedium)
                if ("ping" in info.caps) PingCard(c, c.extras)
                if ("iperf" in info.caps && (c.extras.joined != null || c.apOn)) IperfCard(c, c.extras)
                if ("roam" in info.caps) RoamCard(c, c.extras)
            }
            ModulePage.BLE -> if ("blescan" in info.caps) BleScanCard(c, c.extras)
            ModulePage.SENDER -> {
                ApCard(c)
                if ("beacon" in info.caps) BeaconCard(c, c.extras, ModuleProtocol.compareVersions(info.firmware, "0.2.1") < 0)
            }
            ModulePage.FIRMWARE -> FirmwareCard(c, info) { confirm = true }
        }
        c.error?.let {
            Text(moduleError(it), color = MaterialTheme.colorScheme.error)
            c.usbChip?.let { chip -> Text("USB: $chip · $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Text(stringResource(R.string.module_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The tool groups; a group whose commands the module does not have is not listed. */
@Composable
private fun PageList(c: ModuleController, info: ModuleInfo) {
    val pages = listOf(ModulePage.WLAN, ModulePage.NETWORK, ModulePage.PROBE, ModulePage.BLE, ModulePage.SENDER, ModulePage.FIRMWARE).filter {
        when (it) {
            ModulePage.NETWORK -> "join" in info.caps
            ModulePage.PROBE -> listOf("ping", "roam").any { cap -> cap in info.caps }
            ModulePage.BLE -> "blescan" in info.caps
            else -> true
        }
    }
    SectionCard(stringResource(R.string.module_tools)) {
        pages.forEach { p ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button) { c.page = p },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(p.title), style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(p.summary), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.clearAndSetSemantics { })
            }
        }
    }
}

/** Before an update over Bluetooth to firmware with pairing: without the PIN the module cannot be reached afterwards. */
@Composable
private fun PinUpdateNote(info: ModuleInfo) {
    if (ModuleProtocol.compareVersions(info.firmware, ModuleProtocol.PIN_FIRMWARE) < 0) Text(stringResource(R.string.module_pin_update), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun FirmwareCard(c: ModuleController, info: ModuleInfo, onFlash: () -> Unit) {
    SectionCard(stringResource(R.string.module_page_firmware)) {
        Text(stringResource(R.string.module_firmware, info.firmware), style = MaterialTheme.typography.bodyLarge)
        val bundle = c.bundle
        if (bundle == null) {
            Text(stringResource(R.string.module_fw_none), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@SectionCard
        }
        val state = ModuleProtocol.state(info, bundle.version)
        QualityLabel(
            if (state == ModuleState.UPDATE_AVAILABLE) Quality.FAIR else Quality.GOOD,
            stringResource(if (state == ModuleState.UPDATE_AVAILABLE) R.string.module_update else R.string.module_fw_current, bundle.version),
            compact = true,
        )
        val ota = c.kind == LinkKind.BLE && "ota" in info.caps
        if (c.kind == LinkKind.USB) {
            Text(stringResource(R.string.module_flash_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = onFlash, enabled = c.busy == null, modifier = Modifier.heightIn(min = 44.dp)) { Text(stringResource(R.string.module_flash_button, bundle.version)) }
        } else if (ota) {
            PinUpdateNote(info)
            OutlinedButton(onClick = c.extras::update, enabled = c.busy == null, modifier = Modifier.heightIn(min = 44.dp)) { Text(stringResource(R.string.module_flash_button, bundle.version)) }
        } else Text(stringResource(R.string.module_update_usb), style = MaterialTheme.typography.bodySmall)
        c.extras.otaProgress?.let { p ->
            Text(stringResource(R.string.module_ota_progress, (p * 100).toInt()), style = MaterialTheme.typography.bodyMedium)
            LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
            Text(stringResource(R.string.module_ota_keep), style = MaterialTheme.typography.bodySmall)
        }
    }
    if (c.kind == LinkKind.USB) CustomFlashCard(c)
}

/** Any ESP32 image over USB: for people who want the module for something else. NodusLux tools need the NodusLux firmware, so the way back is spelled out. */
@Composable
private fun CustomFlashCard(c: ModuleController) {
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(c::pickCustom) }
    var confirm by remember { mutableStateOf(false) }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(stringResource(R.string.module_custom_title)) },
        text = { Text(stringResource(R.string.module_custom_warning)) },
        confirmButton = { TextButton(onClick = { confirm = false; c.flashCustom() }) { Text(stringResource(R.string.module_custom_yes)) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } },
    )
    SectionCard(stringResource(R.string.module_custom_title)) {
        Text(stringResource(R.string.module_custom_warning), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = { pick.launch(arrayOf("*/*")) }, enabled = c.busy == null, modifier = Modifier.heightIn(min = 44.dp)) { Text(stringResource(R.string.module_custom_pick)) }
        val bytes = c.customBytes
        if (bytes != null) {
            Text("${c.customName} · ${bytes.size / 1024} KB", style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(stringResource(R.string.module_custom_offset), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(ModuleTools.APP_OFFSET to R.string.module_custom_app, 0x1000 to R.string.module_custom_boot, 0 to R.string.module_custom_full).forEach { (off, label) ->
                    FilterChip(selected = c.customOffset == off, onClick = { c.customOffset = off }, label = { Text(stringResource(label)) })
                }
            }
            Button(onClick = { confirm = true }, enabled = c.busy == null, modifier = Modifier.heightIn(min = 44.dp)) { Text(stringResource(R.string.module_custom_flash, "0x%X".format(c.customOffset))) }
        }
    }
}

@Composable
private fun LinkChoice(c: ModuleController) {
    val items = listOf(LinkKind.USB to R.string.module_usb, LinkKind.BLE to R.string.module_ble)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        items.forEachIndexed { i, (kind, label) ->
            SegmentedButton(selected = c.kind == kind, onClick = { c.kind = kind }, shape = SegmentedButtonDefaults.itemShape(i, items.size), enabled = c.info == null) {
                Text(stringResource(label), maxLines = 1)
            }
        }
    }
}

@Composable
private fun ConnectCard(c: ModuleController, onFlash: () -> Unit) {
    SectionCard(stringResource(R.string.module_title)) {
        Text(stringResource(R.string.module_intro), style = MaterialTheme.typography.bodyMedium)
        LinkChoice(c)
        val connect = @Composable {
            Button(onClick = c::connect, enabled = !c.connecting, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
                if (c.connecting) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.module_connecting))
                } else Text(stringResource(R.string.module_connect))
            }
        }
        if (c.kind == LinkKind.BLE) {
            val permissions = if (Build.VERSION.SDK_INT >= 31) listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
            else listOf(Manifest.permission.ACCESS_FINE_LOCATION)
            PermissionGate(permissions, stringResource(R.string.ble_permission)) { connect() }
            Text(stringResource(R.string.module_pin_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            connect()
            if (c.bundle != null) {
                Text(stringResource(R.string.module_flash_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = onFlash, enabled = !c.connecting, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
                    Text(stringResource(R.string.module_flash_button, c.bundle!!.version))
                }
            }
        }
    }
}

@Composable
private fun FlashCard(c: ModuleController) {
    SectionCard(stringResource(R.string.module_flash_title)) {
        val step = when (c.flashStep) {
            EspFlasher.Step.RESET -> R.string.module_flash_reset
            EspFlasher.Step.ERASE -> R.string.module_flash_erase
            EspFlasher.Step.WRITE -> R.string.module_flash_write
            EspFlasher.Step.VERIFY -> R.string.module_flash_verify
            EspFlasher.Step.RESTART, null -> R.string.module_flash_restart
        }
        Text(stringResource(step) + " · ${(c.flashProgress * 100).toInt()} %", style = MaterialTheme.typography.bodyLarge)
        LinearProgressIndicator(progress = { c.flashProgress }, modifier = Modifier.fillMaxWidth())
        Text(stringResource(R.string.module_flash_keep), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = c::stop, modifier = Modifier.heightIn(min = 44.dp)) { Text(stringResource(R.string.cancel)) }
    }
}

@Composable
private fun ModuleCard(c: ModuleController, info: ModuleInfo, onFlash: () -> Unit) {
    val onHero = NodusLux.extended.onHeroContainer
    Card(
        colors = CardDefaults.cardColors(containerColor = NodusLux.extended.heroContainer, contentColor = onHero),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(Spacing.Card), verticalArrangement = Arrangement.spacedBy(Spacing.Gap)) {
            Text(
                stringResource(R.string.module_connected_via, stringResource(if (c.kind == LinkKind.USB) R.string.module_usb else R.string.module_ble)),
                style = MaterialTheme.typography.labelMedium, maxLines = 1,
            )
            Text("ESP32 · ${info.name}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if ("name" in info.caps) {
                var renaming by remember { mutableStateOf(false) }
                var draft by remember(info.name) { mutableStateOf(info.name) }
                TextButton(onClick = { renaming = true }, enabled = c.busy == null, colors = ButtonDefaults.textButtonColors(contentColor = onHero)) { Text(stringResource(R.string.module_rename)) }
                if (renaming) AlertDialog(
                    onDismissRequest = { renaming = false },
                    title = { Text(stringResource(R.string.module_rename)) },
                    text = {
                        OutlinedTextField(
                            draft, { draft = limitBytes(it, 24) }, singleLine = true, label = { Text(stringResource(R.string.module_name)) },
                            supportingText = { Text(stringResource(R.string.module_name_hint)) }, modifier = Modifier.fillMaxWidth(),
                        )
                    },
                    confirmButton = { TextButton(onClick = { renaming = false; c.rename(draft) }) { Text(stringResource(R.string.module_rename_save)) } },
                    dismissButton = { TextButton(onClick = { renaming = false }) { Text(stringResource(R.string.cancel)) } },
                )
            }
            Text(stringResource(R.string.module_firmware, info.firmware) + " · " + info.mac, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            info.pin?.let {
                Text(stringResource(R.string.module_pin, it), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.module_pin_once), style = MaterialTheme.typography.bodySmall)
            }
            when (ModuleProtocol.state(info, c.bundle?.version)) {
                ModuleState.UPDATE_AVAILABLE -> {
                    Text(stringResource(R.string.module_update, c.bundle?.version.orEmpty()), style = MaterialTheme.typography.bodyMedium)
                    val ota = c.kind == LinkKind.BLE && "ota" in info.caps
                    if (ota) PinUpdateNote(info)
                    if (c.kind == LinkKind.USB || ota) Button(
                        onClick = if (ota) c.extras::update else onFlash,
                        enabled = c.busy == null,
                        colors = ButtonDefaults.buttonColors(containerColor = onHero, contentColor = NodusLux.extended.heroContainer),
                        modifier = Modifier.heightIn(min = 44.dp),
                    ) { Text(stringResource(R.string.module_flash_yes)) }
                    else Text(stringResource(R.string.module_update_usb), style = MaterialTheme.typography.bodySmall)
                    c.extras.otaProgress?.let { p ->
                        Text(stringResource(R.string.module_ota_progress, (p * 100).toInt()), style = MaterialTheme.typography.bodyMedium)
                        LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                        Text(stringResource(R.string.module_ota_keep), style = MaterialTheme.typography.bodySmall)
                    }
                }
                ModuleState.APP_TOO_OLD -> Text(stringResource(R.string.module_app_too_old), style = MaterialTheme.typography.bodyMedium)
                ModuleState.OK -> Unit
            }
            OutlinedButton(
                onClick = c::stop,
                border = androidx.compose.foundation.BorderStroke(1.5.dp, onHero),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = onHero),
                modifier = Modifier.heightIn(min = 44.dp),
            ) { Text(stringResource(R.string.module_disconnect)) }
        }
    }
}
