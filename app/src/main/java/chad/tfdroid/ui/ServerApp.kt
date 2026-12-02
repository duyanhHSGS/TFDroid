package chad.tfdroid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import android.os.SystemClock
import kotlinx.coroutines.delay
import java.util.Locale
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import chad.tfdroid.*
import chad.tfdroid.R
import chad.tfdroid.auth.AuthMode
import chad.tfdroid.listener.ListenerStatus

private enum class Tab(val title: String, val icon: Int) {
    Server("Server", R.drawable.ic_server),
    Config("Config", R.drawable.ic_tune),
    Tools("Tools", R.drawable.ic_shield),
    Logs("Logs", R.drawable.ic_terminal),
    Settings("Settings", R.drawable.ic_palette)
}

@Composable
fun ServerApp(model: ServerModel) {
    var tabName by rememberSaveable { mutableStateOf(Tab.Server.name) }
    val tab = Tab.valueOf(tabName)
    val stateHolder = rememberSaveableStateHolder()
    BackHandler(tab != Tab.Server) { tabName = Tab.Server.name }
    val colors = MaterialTheme.colorScheme
    val d = UiDimensions
    Surface(color = colors.background, modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val wide = maxWidth > maxHeight || maxWidth >= d.wide
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = d.padding, vertical = d.spacing),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(d.spacing)
                ) {
                    Icon(painterResource(R.drawable.ic_server), null, tint = colors.primary, modifier = Modifier.size(d.icon))
                    Text("TFDroid", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = { tabName = Tab.Settings.name }) {
                        Icon(Icons.Default.Settings, "Appearance settings", modifier = Modifier.size(d.navIcon))
                    }
                }
                Row(Modifier.weight(1f)) {
                    if (wide) {
                        Surface(color = colors.surface, modifier = Modifier.width(d.navWidth).fillMaxHeight()) {
                            Column(
                                Modifier.verticalScroll(rememberScrollState()).padding(d.compact),
                                verticalArrangement = Arrangement.spacedBy(d.compact),
                            ) {
                                Tab.entries.forEach { item ->
                                    Row(
                                        Modifier.fillMaxWidth().heightIn(min = d.navItem)
                                            .background(if (item == tab) colors.primaryContainer else colors.surface, MaterialTheme.shapes.medium)
                                            .selectable(item == tab, role = Role.Tab, onClick = { tabName = item.name })
                                            .padding(d.compact),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(d.compact),
                                    ) {
                                        Icon(painterResource(item.icon), null, tint = if (item == tab) colors.primary else colors.onSurfaceVariant, modifier = Modifier.size(d.navIcon))
                                        Text(item.title, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                        stateHolder.SaveableStateProvider(tab.name) {
                            if (tab == Tab.Logs) {
                                LogsScreen(model)
                            } else Column(
                                Modifier.widthIn(max = d.contentWidth).fillMaxWidth()
                                    .verticalScroll(rememberScrollState()).padding(d.padding),
                                verticalArrangement = Arrangement.spacedBy(d.section)
                            ) {
                                when (tab) {
                                    Tab.Server -> ServerScreen(model) { tabName = Tab.Config.name }
                                    Tab.Config -> ConfigScreen(model)
                                    Tab.Tools -> ToolsPanel(model)
                                    Tab.Logs -> Unit
                                    Tab.Settings -> SettingsScreen(model)
                                }
                            }
                        }
                    }
                }
                if (!wide) {
                    Surface(color = colors.surface) {
                        Row(Modifier.fillMaxWidth().padding(vertical = d.compact)) {
                            Tab.entries.forEach { item ->
                                Column(
                                    Modifier.weight(1f).heightIn(min = d.navItem)
                                        .selectable(item == tab, role = Role.Tab, onClick = { tabName = item.name }),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(d.compact),
                                ) {
                                    Box(
                                        Modifier.background(if (item == tab) colors.primaryContainer else colors.surface, MaterialTheme.shapes.large)
                                            .padding(horizontal = d.spacing, vertical = d.compact),
                                    ) {
                                        Icon(painterResource(item.icon), null, tint = if (item == tab) colors.primary else colors.onSurfaceVariant, modifier = Modifier.size(d.navIcon))
                                    }
                                    Text(item.title, style = MaterialTheme.typography.labelMedium, maxLines = 2,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun PanelError(message: String) {
    Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
}

@Composable
internal fun CopyButton(label: String, value: String, enabled: Boolean = true, sensitive: Boolean = false) {
    val context = LocalContext.current
    OutlinedButton(
        onClick = {
            val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
            val clip = android.content.ClipData.newPlainText(label, value)
            if (sensitive) clip.description.extras = android.os.PersistableBundle().apply {
                putBoolean("android.content.extra.IS_SENSITIVE", true)
            }
            clipboard.setPrimaryClip(clip)
            android.widget.Toast.makeText(context, "Copied", android.widget.Toast.LENGTH_SHORT).show()
        }, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = UiDimensions.touch)
    ) { Text(label) }
}

@Composable
private fun ServerScreen(model: ServerModel, configure: () -> Unit) {
    val d = UiDimensions
    val colors = MaterialTheme.colorScheme
    val listener = model.listener
    val running = listener.status == ListenerStatus.Running
    val starting = listener.status == ListenerStatus.Starting
    val started = listener.startedAt
    var elapsed by remember(started) { mutableLongStateOf(0L) }
    LaunchedEffect(started) {
        if (started != null) while (true) {
            elapsed = (SystemClock.elapsedRealtime() - started).coerceAtLeast(0) / 1000
            delay(1000)
        }
    }
    val uptime = if (started == null) "-" else String.format(Locale.ROOT, "%02d:%02d:%02d", elapsed / 3600, elapsed / 60 % 60, elapsed % 60)
    ExpandablePanel("Listener status", listener.status.label, R.drawable.ic_server, initiallyOpen = true, footer = {
        Button(
            onClick = { if (running || starting) model.stop() else model.start() },
            enabled = running || starting || (!listener.inProgress && model.canStartListener),
            modifier = Modifier.fillMaxWidth().heightIn(min = d.touch),
            colors = if (running) ButtonDefaults.buttonColors(containerColor = colors.errorContainer, contentColor = colors.onErrorContainer)
                else ButtonDefaults.buttonColors(),
            contentPadding = d.buttonPadding
        ) {
            Icon(if (running || starting) Icons.Default.Close else Icons.Default.PlayArrow, null)
            Spacer(Modifier.width(d.compact))
            Text(when (listener.status) {
                ListenerStatus.Running -> "Stop listener"
                ListenerStatus.Starting -> "Cancel start"
                ListenerStatus.Stopping -> "Stopping..."
                else -> "Start listener"
            })
        }
    }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(d.spacing)) {
            Box(Modifier.size(d.compact).background(
                when (listener.status) {
                    ListenerStatus.Running -> colors.secondary
                    ListenerStatus.Error -> colors.error
                    ListenerStatus.Starting, ListenerStatus.Stopping -> colors.tertiary
                    else -> colors.onSurfaceVariant
                }, MaterialTheme.shapes.small))
            Text(listener.status.label, style = MaterialTheme.typography.headlineMedium,
                color = if (running) colors.secondary else colors.onSurface)
        }
        listener.error?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.error)
        }
        if (!listener.inProgress) model.listenerStartIssue?.let { Note(it) }
        ExpandablePanel("Runtime metrics", "$uptime - ${listener.requests} requests", R.drawable.ic_chart, initiallyOpen = true) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                if (maxWidth >= d.paletteGridWidth) {
                    Row(horizontalArrangement = Arrangement.spacedBy(d.compact)) {
                        Metric("Uptime", uptime, Modifier.weight(1f))
                        Metric("Requests", listener.requests.toString(), Modifier.weight(1f))
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(d.compact)) {
                        Metric("Uptime", uptime, Modifier.fillMaxWidth())
                        Metric("Requests", listener.requests.toString(), Modifier.fillMaxWidth())
                    }
                }
            }
        }

    }
    val local = listener.activeAddress?.endpointBase
    val public = model.forwarding.activeOrigin
    ExpandablePanel("Connection", if (local == null) "Listener inactive" else "MCP over Streamable HTTP", R.drawable.ic_link, initiallyOpen = true) {
        val mode = model.auth.activeMode
        if (local != null && mode != null) {
            EndpointLinks("Local", local, mode)
            public?.let { EndpointLinks("Grox", it, mode) }
        }
        if (listener.activeAddress?.let { it != listener.config.address } == true) {
            Note("Configured address applies on next start.")
        }
        OutlinedButton(onClick = configure, modifier = Modifier.fillMaxWidth().heightIn(min = d.touch)) {
            Text("Edit configuration")
        }
    }
    if (model.developerMode) ExpandablePanel("Runtime diagnostics", "${listener.requests} responses", R.drawable.ic_chart) {
        Text("HTTP 200: ${listener.successfulRequests}")
        Text("HTTP 404: ${listener.notFoundRequests}")
        Text("Other responses: ${listener.requests - listener.successfulRequests - listener.notFoundRequests}")
        Text("Listener: ${listener.activeAddress?.authority ?: "Inactive"}")
        Text("Android API: ${android.os.Build.VERSION.SDK_INT}")
        Text("Process ID: ${android.os.Process.myPid()}")
        Text("Internet permission: ${if (LocalContext.current.checkSelfPermission(android.Manifest.permission.INTERNET) == android.content.pm.PackageManager.PERMISSION_GRANTED) "Granted" else "Denied"}")
        Note("Counters represent completed HTTP responses in the most recent server session.")
    }
}

@Composable
private fun EndpointLinks(label: String, origin: String, mode: AuthMode) {
    Text(label, style = MaterialTheme.typography.titleMedium)
    if (mode != AuthMode.OAuth) {
        Text("$origin/mcp", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
        CopyButton("Copy $label no-auth link", "$origin/mcp")
    }
    mode.protectedPath?.let { path ->
        Text("$origin$path", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
        CopyButton("Copy $label OAuth link", "$origin$path")
    }
    Note("Health: $origin/health")
}

@Composable
private fun Metric(label: String, value: String, modifier: Modifier = Modifier) {
    val d = UiDimensions
    Column(modifier.background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.medium).padding(d.spacing),
        verticalArrangement = Arrangement.spacedBy(d.compact)) {
        Note(label)
        Text(value, style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
internal fun ExpandablePanel(
    title: String, summary: String, icon: Int, initiallyOpen: Boolean = false,
    expanded: Boolean? = null, onExpand: (() -> Unit)? = null,
    headerAction: (@Composable () -> Unit)? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    var localOpen by rememberSaveable { mutableStateOf(initiallyOpen) }
    val open = expanded ?: localOpen
    val toggle = onExpand ?: { localOpen = !localOpen }
    val d = UiDimensions
    val colors = MaterialTheme.colorScheme
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = colors.surface)) {
        Row(
            Modifier.fillMaxWidth().semantics { stateDescription = if (open) "Expanded" else "Collapsed" }
                .clickable(onClick = toggle).padding(d.padding),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(d.spacing),
        ) {
            Icon(painterResource(icon), null, tint = colors.primary, modifier = Modifier.size(d.icon))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Note(summary)
            }
            headerAction?.invoke()
            Icon(painterResource(if (open) R.drawable.ic_collapse else R.drawable.ic_expand), null, tint = colors.onSurfaceVariant)
        }
        if (open) Column(Modifier.padding(start = d.padding, end = d.padding, bottom = d.padding),
            verticalArrangement = Arrangement.spacedBy(d.spacing), content = content)
        if (footer != null) Column(Modifier.padding(start = d.padding, end = d.padding, bottom = d.padding),
            verticalArrangement = Arrangement.spacedBy(d.spacing), content = footer)
    }
}

@Composable
internal fun <T> Selector(label: String, values: List<T>, selected: T, enabled: Boolean = true, name: (T) -> String, choose: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val d = UiDimensions
    Column(verticalArrangement = Arrangement.spacedBy(d.compact)) {
        Text(label, style = MaterialTheme.typography.titleMedium)
        Box {
            OutlinedButton(onClick = { open = true }, enabled = enabled,
                modifier = Modifier.fillMaxWidth().heightIn(min = d.touch)) {
                Text(name(selected), modifier = Modifier.weight(1f))
                Icon(painterResource(R.drawable.ic_expand), null)
            }
            DropdownMenu(expanded = open && enabled, onDismissRequest = { open = false }) {
                values.forEach { value ->
                    DropdownMenuItem(text = { Text(name(value), style = MaterialTheme.typography.bodyLarge) },
                        onClick = { open = false; choose(value) },
                        trailingIcon = if (value == selected) { { Icon(Icons.Default.Check, "Selected") } } else null)
                }
            }
        }
    }
}

@Composable
private fun <T> Choices(values: List<T>, selected: T, enabled: Boolean = true, label: (T) -> String, choose: (T) -> Unit) {
    val d = UiDimensions
    values.forEach { item ->
        OutlinedCard(onClick = { choose(item) }, enabled = enabled, modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.outlinedCardColors(
                containerColor = if (selected == item) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
            )) {
            Row(Modifier.fillMaxWidth().heightIn(min = d.touch).padding(horizontal = d.spacing),
                verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = selected == item, onClick = null, enabled = enabled)
                Spacer(Modifier.width(d.spacing))
                Text(label(item), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
internal fun SecretField(label: String, value: String, change: (String) -> Unit) {
    var visible by remember(label) { mutableStateOf(false) }
    OutlinedTextField(
        value = value, onValueChange = change, label = { Text(label) }, singleLine = true,
        modifier = Modifier.fillMaxWidth(), textStyle = MaterialTheme.typography.bodyLarge,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    painterResource(if (visible) R.drawable.ic_visibility_off else R.drawable.ic_visibility),
                    contentDescription = if (visible) "Hide credential" else "Show credential",
                    modifier = Modifier.size(UiDimensions.navIcon),
                )
            }
        },
    )
}

@Composable
private fun ConfigScreen(model: ServerModel) {
    ListenerPanel(model.listener, model.canStartListener, model::start, model::stop)
    ForwardingPanel(model.forwarding, model::connectForwarding)
    AuthPanel(model.auth, model::applyAuth)
}

@Composable
private fun LogsScreen(model: ServerModel) {
    val d = UiDimensions
    val colors = MaterialTheme.colorScheme
    var search by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("All") }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    val filtered = remember(model.logs, search, filter) {
        model.logs.filter { entry ->
            (filter == "All" || entry.level.label == filter) &&
                (search.isBlank() || entry.formatted().contains(search, ignoreCase = true))
        }.asReversed()
    }
    LazyColumn(Modifier.widthIn(max = d.contentWidth).fillMaxSize(),
        contentPadding = PaddingValues(d.padding),
        verticalArrangement = Arrangement.spacedBy(d.spacing)) {
        item {
            Text("Runtime logs", style = MaterialTheme.typography.headlineSmall)
        }
        item {
            ExpandablePanel("Filter", "${filtered.size} of ${model.logs.size} entries", R.drawable.ic_terminal, initiallyOpen = true) {
                OutlinedTextField(value = search, onValueChange = { search = it },
                    label = { Text("Search logs") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = if (search.isNotEmpty()) { { IconButton(onClick = { search = "" }) { Icon(Icons.Default.Close, "Clear search") } } } else null,
                    textStyle = MaterialTheme.typography.bodyLarge)
                Selector("Severity", listOf("All") + LogLevel.entries.map { it.label }, filter, name = { it }) { filter = it }
                Selector("Log level", LogLevel.entries, model.logLevel, name = { it.label }, choose = model::changeLevel)
                Note("${filtered.size} of ${model.logs.size} entries - newest first")
                CopyButton("Copy logs", filtered.joinToString("\n") { it.formatted() }, filtered.isNotEmpty())
                OutlinedButton(onClick = { confirmClear = true }, enabled = model.logs.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = d.touch)) { Text("Clear logs") }
            }
        }
        if (filtered.isEmpty()) item { Note(if (model.logs.isEmpty()) "No logs." else "No matching logs.") }
        items(filtered) { entry ->
            val tint = when (entry.level) {
                LogLevel.Debug -> colors.onSurfaceVariant
                LogLevel.Info -> colors.primary
                LogLevel.Warning -> colors.tertiary
                LogLevel.Error -> colors.error
            }
            ExpandablePanel(entry.level.label, entry.formatted().take(96) + if (entry.formatted().length > 96) "..." else "", R.drawable.ic_terminal) {
                Text(entry.formatted(), color = tint, style = MaterialTheme.typography.bodyMedium)
                CopyButton("Copy entry", entry.formatted())
            }
        }
        item { Note("Last 200 entries. Credentials are excluded.") }
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Clear all logs?") },
        text = { Text("This removes all runtime log entries.") },
        confirmButton = { TextButton(onClick = { model.clearLogs(); confirmClear = false }) { Text("Clear") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
    )
}

@Composable
private fun PaletteCard(palette: ThemePalette, model: ServerModel, modifier: Modifier = Modifier) {
    val d = UiDimensions
    val colors = MaterialTheme.colorScheme
    val c = palette.colors(model.appearance)
    val selected = model.palette == palette
    OutlinedCard(
        onClick = { model.changePalette(palette) },
        modifier = modifier,
        border = androidx.compose.foundation.BorderStroke(
            if (selected) d.selectedBorder else d.border,
            if (selected) colors.primary else colors.outlineVariant,
        ),
        colors = CardDefaults.outlinedCardColors(
            containerColor = if (selected) colors.primaryContainer else colors.surfaceVariant,
        ),
    ) {
        Column(Modifier.padding(d.spacing), verticalArrangement = Arrangement.spacedBy(d.compact)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(palette.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (selected) Icon(Icons.Default.Check, "Selected", tint = colors.primary)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(d.compact)) {
                listOf(c.accent, c.secondary, c.background, c.raised).forEach { color ->
                    Box(Modifier.weight(1f).height(d.swatch).background(color, MaterialTheme.shapes.small))
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen(model: ServerModel) {
    val d = UiDimensions
    Text("Settings", style = MaterialTheme.typography.headlineSmall)
    ExpandablePanel("UI size", "${model.uiScale}%", R.drawable.ic_scale) {
        Text("${model.uiScale}%", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
        CompositionLocalProvider(LocalDensity provides LocalSystemDensity.current) {
            Slider(
                value = model.uiScale.toFloat(),
                onValueChange = { model.changeScale(it.roundToInt()) },
                valueRange = UiScale.MIN.toFloat()..UiScale.MAX.toFloat(),
                steps = UiScale.SLIDER_STEPS,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${UiScale.MIN}%", style = MaterialTheme.typography.labelMedium)
            Text("${UiScale.MAX}%", style = MaterialTheme.typography.labelMedium)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(d.compact)) {
            OutlinedButton(
                onClick = { model.changeScale(model.uiScale - UiScale.STEP) },
                enabled = model.uiScale > UiScale.MIN,
                modifier = Modifier.weight(1f).heightIn(min = d.touch),
                contentPadding = PaddingValues(d.compact),
            ) { Text("-") }
            OutlinedButton(
                onClick = { model.changeScale(UiScale.DEFAULT) },
                modifier = Modifier.weight(2f).heightIn(min = d.touch),
                contentPadding = PaddingValues(d.compact),
            ) { Text("Reset size") }
            OutlinedButton(
                onClick = { model.changeScale(model.uiScale + UiScale.STEP) },
                enabled = model.uiScale < UiScale.MAX,
                modifier = Modifier.weight(1f).heightIn(min = d.touch),
                contentPadding = PaddingValues(d.compact),
            ) { Text("+") }
        }
        Note("Adjusts text, icons, controls and spacing.")
    }
    ExpandablePanel("Appearance", "${model.palette.name} - ${model.appearance.label}", R.drawable.ic_palette) {
        ExpandablePanel("Color theme", model.palette.name, R.drawable.ic_palette) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val columns = if (maxWidth >= d.paletteGridWidth) 2 else 1
                Column(verticalArrangement = Arrangement.spacedBy(d.spacing)) {
                    ThemePalette.entries.chunked(columns).forEach { pair ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(d.spacing)) {
                            pair.forEach { PaletteCard(it, model, Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
        ExpandablePanel("Brightness", model.appearance.label, R.drawable.ic_palette) {
            Choices(Appearance.entries, model.appearance, label = { it.label }, choose = model::changeAppearance)
        }
        OutlinedButton(
            onClick = model::resetAppearance,
            modifier = Modifier.fillMaxWidth().heightIn(min = d.touch),
        ) { Text("Restore default appearance") }
    }
    ExpandablePanel("Developer mode", if (model.developerMode) "Enabled" else "Disabled", R.drawable.ic_terminal) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Advanced diagnostics", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Switch(checked = model.developerMode, onCheckedChange = model::changeDeveloperMode)
        }
        Note("Show HTTP response counters, listener state and runtime information on the Server screen.")
    }
    ExpandablePanel("About", "TFDroid v0.1.3-dev", R.drawable.ic_server) {
        Text("TFDroid - v0.1.3-dev", style = MaterialTheme.typography.bodyLarge)
        Note("Local MCP server")
    }
}
