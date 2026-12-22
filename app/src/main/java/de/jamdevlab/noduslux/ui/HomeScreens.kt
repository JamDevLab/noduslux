package de.jamdevlab.noduslux.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.contentDescription
import de.jamdevlab.noduslux.core.DeviceSummary
import android.text.format.DateUtils
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.OutlinedCard
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.jamdevlab.noduslux.BuildConfig
import de.jamdevlab.noduslux.R
import de.jamdevlab.noduslux.core.QualityScale
import de.jamdevlab.noduslux.core.Tile
import de.jamdevlab.noduslux.core.TileConfig
import de.jamdevlab.noduslux.core.ToolId
import de.jamdevlab.noduslux.data.Settings
import de.jamdevlab.noduslux.net.NetworkSnapshot
import de.jamdevlab.noduslux.net.Transport
import de.jamdevlab.noduslux.ui.theme.NodusLux
import de.jamdevlab.noduslux.ui.theme.Spacing
import de.jamdevlab.noduslux.ui.theme.ThemeMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    net: NetworkSnapshot,
    known: DeviceSummary?,
    tiles: List<Tile>,
    open: (Screen) -> Unit,
    onRefresh: () -> Unit,
    showKnown: Boolean = true,
    moduleSeen: Boolean = false,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.nav_overview)) },
                actions = {
                    IconButton(onClick = { open(Screen.Settings) }) { Icon(NodusIcons.Settings, stringResource(R.string.settings)) }
                },
            )
        },
    ) { padding ->
        // Four tiles per row on phones (S24: ~384 dp); three when that leaves fewer empty cells in the last row.
        val visible = remember(tiles) { tiles.filter { it.visible } }
        val shown = visible.size
        val cols = if (shown % 4 == 0 || (4 - shown % 4) <= (3 - shown % 3) % 3) 4 else 3
        PullRefresh(onRefresh, Modifier.padding(padding)) { LazyVerticalGrid(
            columns = GridCells.Fixed(cols),
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = Spacing.Edge, end = Spacing.Edge, top = 0.dp, bottom = Spacing.Edge),
            horizontalArrangement = Arrangement.spacedBy(Spacing.Gap),
            verticalArrangement = Arrangement.spacedBy(Spacing.Gap),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) { NetworkCard(net, open, onRefresh) }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.home_my_tools).uppercase(),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f).semantics { heading() },
                    )
                    TextButton(onClick = { open(Screen.EditTiles) }) {
                        Icon(NodusIcons.Edit, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.home_customize))
                    }
                }
            }
            items(visible, key = { it.tool.key }) { tile ->
                TileBox(NodusIcons.of(tile.tool), stringResource(tile.tool.shortTitle())) { open(Screen.Tool(tile.tool)) }
            }
            if (known != null && showKnown) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    KnownDevicesCard(known, net.ssid ?: stringResource(networkTitle(net))) { open(Screen.Tool(ToolId.SCAN)) }
                }
            }
            if (moduleSeen) item(span = { GridItemSpan(maxLineSpan) }) { ModuleCard { open(Screen.Tool(ToolId.MODULE)) } }
        } }
    }
}

/** Compact entry to the ESP32 module, shown once a module was connected. */
@Composable
private fun ModuleCard(onClick: () -> Unit) {
    OutlinedCard(
        onClick = onClick,
        shape = RoundedCornerShape(Spacing.Corner),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = Spacing.Card, vertical = Spacing.Inner), verticalAlignment = Alignment.CenterVertically) {
            Icon(NodusIcons.Chip, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.tool_module), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f).padding(start = Spacing.Card))
            Text(stringResource(R.string.home_module_hint), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Icon(NodusIcons.Right, null, Modifier.padding(start = Spacing.Inner).size(20.dp))
        }
    }
}

@Composable
private fun NetworkCard(net: NetworkSnapshot, open: (Screen) -> Unit, onRefresh: () -> Unit) {
    val context = LocalContext.current
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) onRefresh() }
    val hasLocation = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    val onHero = NodusLux.extended.onHeroContainer
    Card(
        colors = CardDefaults.cardColors(containerColor = NodusLux.extended.heroContainer, contentColor = onHero),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(Spacing.Card), verticalArrangement = Arrangement.spacedBy(Spacing.Gap)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    OneLine(statusLine(net), MaterialTheme.typography.labelMedium)
                    OneLine(net.ssid ?: stringResource(networkTitle(net)), MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), min = 14)
                }
                if (net.vpn) Icon(NodusIcons.Lock, stringResource(R.string.net_vpn_active), Modifier.padding(start = 8.dp).size(20.dp))
                net.rssi?.let { rssi ->
                    val quality = QualityScale.wifiRssi(rssi)
                    val word = qualityWord(quality)
                    // The number stays big as in the draft; icon and word carry the rating (never color alone).
                    Column(
                        horizontalAlignment = Alignment.End,
                        modifier = Modifier.padding(start = 8.dp).semantics(mergeDescendants = true) { contentDescription = "$rssi dBm, $word" },
                    ) {
                        Text("$rssi", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(qualityIcon(quality), null, Modifier.size(12.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("dBm · $word", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                }
            }
            if (net.transport == Transport.NONE) return@Column
            // One row: DNS only when it is not the gateway (the usual home router case).
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Field(stringResource(R.string.net_ip), net.ipv4 ?: "–", Modifier.weight(1f))
                Field(stringResource(R.string.net_gateway), net.gateway ?: "–", Modifier.weight(1f))
                net.dns.firstOrNull()?.takeIf { it != net.gateway }?.let { Field(stringResource(R.string.net_dns), it, Modifier.weight(1f)) }
            }
            if (net.transport == Transport.WIFI && net.ssid == null && !hasLocation) {
                Text(
                    stringResource(R.string.net_show_name),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier
                        .clickable(role = Role.Button) { askLocation.launch(Manifest.permission.ACCESS_FINE_LOCATION) }
                        .padding(vertical = 6.dp),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Mint on deep petrol, as in the mockups: the strongest action on the screen.
                Button(
                    onClick = { open(Screen.Tool(ToolId.PING, net.gateway)) },
                    enabled = net.gateway != null,
                    colors = ButtonDefaults.buttonColors(containerColor = onHero, contentColor = NodusLux.extended.heroContainer),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                ) { Text(stringResource(R.string.net_ping_gateway), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                OutlinedButton(
                    onClick = { open(Screen.Tool(ToolId.SCAN)) },
                    border = BorderStroke(1.5.dp, onHero),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = onHero),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                ) { Text(stringResource(R.string.net_scan), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
}

/** "5 GHz · Kanal 36 · 866 Mbit/s" above the network name; "connected" only when there is nothing else to say. */
@Composable
private fun statusLine(net: NetworkSnapshot): String {
    if (net.transport == Transport.NONE) return stringResource(R.string.net_none)
    val parts = listOfNotNull(
        net.frequencyMhz?.let { if (it >= 5900) "6 GHz" else if (it >= 4900) "5 GHz" else "2,4 GHz" },
        net.channel?.let { stringResource(R.string.net_channel, it) },
        net.linkSpeedMbps?.let { "$it Mbit/s" },
    )
    return if (parts.isEmpty()) stringResource(R.string.net_connected, stringResource(networkTitle(net))) else parts.joinToString(" · ")
}

private fun networkTitle(net: NetworkSnapshot) = when (net.transport) {
    Transport.WIFI -> R.string.net_wifi
    Transport.CELLULAR -> R.string.net_cellular
    Transport.ETHERNET -> R.string.net_ethernet
    Transport.NONE -> R.string.net_none
}

@Composable
private fun Field(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        OneLine(value, MaterialTheme.typography.titleSmall, min = 10)
    }
}

/** One line that shrinks instead of wrapping or cutting (long SSIDs, IPv4 addresses, large system font). */
@Composable
private fun OneLine(text: String, style: androidx.compose.ui.text.TextStyle, min: Int = 9) {
    BasicText(
        text,
        style = style.copy(color = androidx.compose.material3.LocalContentColor.current),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        autoSize = TextAutoSize.StepBased(minFontSize = min.sp, maxFontSize = style.fontSize),
    )
}

@Composable
internal fun TileBox(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    highlight: Boolean = false,
    onClick: () -> Unit,
) {
    OutlinedCard(
        onClick = onClick,
        shape = RoundedCornerShape(Spacing.Corner),
        colors = CardDefaults.outlinedCardColors(
            containerColor = if (highlight) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
        ),
        border = BorderStroke(1.dp, if (highlight) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.heightIn(min = 68.dp).semantics(mergeDescendants = true) { },
    ) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(icon, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
            // Shrinks long labels (or large system font) to one line instead of breaking words.
            BasicText(
                label,
                style = MaterialTheme.typography.labelMedium.copy(color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center),
                maxLines = 1,
                // 1 sp steps: the default 0.25 sp needs about twice the text layouts per tile.
                autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = MaterialTheme.typography.labelMedium.fontSize, stepSize = 1.sp),
            )
        }
    }
}

@Composable
private fun KnownDevicesCard(s: DeviceSummary, network: String, onAll: () -> Unit) {
    OutlinedCard(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
    ) {
        Column(Modifier.padding(start = 14.dp, end = 4.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.home_known_title, network),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                TextButton(onClick = onAll) { Text(stringResource(R.string.home_all_short)) }
            }
            Row(Modifier.padding(end = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Stat(s.online, stringResource(R.string.scan_online), MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                Stat(s.new, stringResource(R.string.scan_new_short), NodusLux.extended.warningContainer, NodusLux.extended.onWarningContainer, Modifier.weight(1f))
                Stat(s.offline, stringResource(R.string.scan_offline), MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant, Modifier.weight(1f))
            }
            val ago = DateUtils.getRelativeTimeSpanString(s.lastScan, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
                .replaceFirstChar { it.lowercase() }
            Text(stringResource(R.string.home_last_scan, ago), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Stat(value: Int, label: String, container: Color, valueColor: Color, modifier: Modifier) {
    Surface(shape = RoundedCornerShape(12.dp), color = container, modifier = modifier) {
        Column(Modifier.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$value", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = valueColor)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
fun EditTilesScreen(
    tiles: List<Tile>,
    onChange: (List<Tile>) -> Unit,
    onBack: () -> Unit,
    showKnown: Boolean = true,
    onShowKnown: (Boolean) -> Unit = {},
) {
    ToolScaffold(stringResource(R.string.home_customize), onBack, actions = {
        TextButton(onClick = { onChange(TileConfig.DEFAULT); onShowKnown(true) }) { Text(stringResource(R.string.reset)) }
    }) {
        Text(stringResource(R.string.edit_tiles_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
        ListItem(
            headlineContent = { Text(stringResource(R.string.home_known_card)) },
            leadingContent = { Icon(NodusIcons.Lan, null) },
            trailingContent = { Switch(checked = showKnown, onCheckedChange = null) },
            modifier = Modifier.toggleable(value = showKnown, role = Role.Switch, onValueChange = onShowKnown),
        )
        HorizontalDivider()
        tiles.forEachIndexed { index, tile ->
            val name = stringResource(tile.tool.title())
            ListItem(
                headlineContent = { Text(name) },
                leadingContent = { Icon(NodusIcons.of(tile.tool), null) },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { onChange(TileConfig.move(tiles, index, index - 1)) }, enabled = index > 0) {
                            Icon(NodusIcons.Up, stringResource(R.string.move_up, name))
                        }
                        IconButton(onClick = { onChange(TileConfig.move(tiles, index, index + 1)) }, enabled = index < tiles.lastIndex) {
                            Icon(NodusIcons.Down, stringResource(R.string.move_down, name))
                        }
                        Switch(checked = tile.visible, onCheckedChange = null)
                    }
                },
                modifier = Modifier.toggleable(
                    value = tile.visible,
                    role = Role.Switch,
                    onValueChange = { v -> onChange(tiles.map { if (it.tool == tile.tool) it.copy(visible = v) else it }) },
                ),
            )
            HorizontalDivider()
        }
    }
}

/** Tool groups from the draft; only groups with built tools are shown. */
private val GROUPS = listOf(
    Triple(R.string.group_network, NodusIcons.Lan, listOf(ToolId.PING, ToolId.SCAN, ToolId.PORTS, ToolId.TRACE, ToolId.WOL, ToolId.MTU, ToolId.IPERF)),
    Triple(R.string.group_internet, NodusIcons.Dns, listOf(ToolId.DNS, ToolId.TLS, ToolId.WHOIS, ToolId.PUBLIC_IP, ToolId.DNSBENCH, ToolId.SPEEDTEST, ToolId.IPV6, ToolId.CAPTIVE, ToolId.DNSLEAK, ToolId.NTP)),
    Triple(R.string.tool_wifi, NodusIcons.Wifi, listOf(ToolId.WIFI, ToolId.ROAMING)),
    Triple(R.string.tool_cell, NodusIcons.Cell, listOf(ToolId.CELL)),
    Triple(R.string.group_vpn, NodusIcons.Lock, listOf(ToolId.VPN)),
    Triple(R.string.devices_bluetooth, NodusIcons.Bluetooth, listOf(ToolId.BLE, ToolId.TRACKER)),
    Triple(R.string.group_services, NodusIcons.Grid, listOf(ToolId.IPCALC, ToolId.MDNS, ToolId.SSDP)),
    Triple(R.string.group_router, NodusIcons.Lan, listOf(ToolId.FRITZ, ToolId.IGD)),
    Triple(R.string.group_pro, NodusIcons.Terminal, listOf(ToolId.TCP, ToolId.HTTP, ToolId.MQTT, ToolId.SNMP)),
    Triple(R.string.devices_module, NodusIcons.Chip, listOf(ToolId.MODULE)),
)

@Composable
fun AllToolsScreen(open: (Screen) -> Unit, onBack: (() -> Unit)?) {
    var query by rememberSaveable { mutableStateOf("") }
    // Several groups can be open; the set survives opening a tool and coming back.
    var expanded by rememberSaveable { mutableStateOf(intArrayOf(R.string.group_network)) }
    ToolScaffold(stringResource(R.string.nav_tools), onBack) {
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            label = { Text(stringResource(R.string.tools_search)) },
            placeholder = { Text(stringResource(R.string.tools_search_hint)) },
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier.fillMaxWidth(),
        )
        if (query.isNotBlank()) {
            val q = query.trim().lowercase()
            val hits = ToolId.entries.filter { it.listed }.filter { t -> listOf(stringResource(t.title()), stringResource(t.summary()), t.key).any { q in it.lowercase() } }
            if (hits.isEmpty()) Text(stringResource(R.string.tools_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
            hits.forEach { ToolRow(it, open) }
            return@ToolScaffold
        }
        GROUPS.forEach { (name, icon, tools) ->
            val isOpen = name in expanded
            OutlinedCard(
                shape = RoundedCornerShape(Spacing.Corner),
                colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                modifier = Modifier.fillMaxWidth().animateContentSize(),
            ) {
                val label = stringResource(name)
                val openText = stringResource(R.string.state_expanded)
                val closedText = stringResource(R.string.state_collapsed)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .clickable(role = Role.Button) { expanded = if (isOpen) expanded.filter { it != name }.toIntArray() else expanded + name }
                        .semantics { stateDescription = if (isOpen) openText else closedText }
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f).padding(start = 12.dp))
                    Text("${tools.size}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Icon(if (isOpen) NodusIcons.Up else NodusIcons.Down, null, Modifier.padding(start = 8.dp).size(20.dp))
                }
                if (isOpen) Column(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    tools.forEach { ToolRow(it, open) }
                }
            }
        }
    }
}

@Composable
private fun ToolRow(tool: ToolId, open: (Screen) -> Unit) {
    Surface(
        onClick = { open(Screen.Tool(tool)) },
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = Spacing.Card, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(NodusIcons.of(tool), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.padding(start = 12.dp)) {
                Text(stringResource(tool.title()), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(tool.summary()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            }
        }
    }
}

@Composable
fun SettingsScreen(settings: Settings, onChange: ((Settings) -> Settings) -> Unit, onBack: () -> Unit) {
    val uri = LocalUriHandler.current
    ToolScaffold(stringResource(R.string.settings), onBack) {
        Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        listOf(
            ThemeMode.SYSTEM to R.string.theme_system,
            ThemeMode.LIGHT to R.string.theme_light,
            ThemeMode.DARK to R.string.theme_dark,
        ).forEach { (mode, label) ->
            Row(
                Modifier.fillMaxWidth()
                    .selectable(settings.themeMode == mode, role = Role.RadioButton) { onChange { it.copy(themeMode = mode) } }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = settings.themeMode == mode, onClick = null)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(label))
            }
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_dynamic)) },
                supportingContent = { Text(stringResource(R.string.settings_dynamic_hint)) },
                trailingContent = { Switch(checked = settings.dynamicColor, onCheckedChange = null) },
                modifier = Modifier.toggleable(settings.dynamicColor, role = Role.Switch) { v -> onChange { it.copy(dynamicColor = v) } },
            )
        }
        HorizontalDivider()
        Text(stringResource(R.string.about), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        Text(stringResource(R.string.about_line, BuildConfig.VERSION_NAME))
        TextButton(onClick = { uri.openUri("https://github.com/JamDevLab/noduslux") }) { Text(stringResource(R.string.about_source)) }
    }
}
