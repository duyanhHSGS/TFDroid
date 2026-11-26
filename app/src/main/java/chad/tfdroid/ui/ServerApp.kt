package chad.tfdroid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import chad.tfdroid.*

private enum class Tab(val title: String, val icon: ImageVector) {
    Server("Server", Icons.Default.Home),
    Config("Config", Icons.Default.Build),
    Logs("Logs", Icons.AutoMirrored.Filled.List),
    Settings("Settings", Icons.Default.Settings)
}

@Composable
fun ServerApp(model: ServerModel) {
    var tabName by rememberSaveable { mutableStateOf(Tab.Server.name) }
    val tab = Tab.valueOf(tabName)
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
                    Icon(Icons.Default.Home, null, tint = colors.primary, modifier = Modifier.size(d.icon))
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
                                        Icon(item.icon, null, tint = if (item == tab) colors.primary else colors.onSurfaceVariant, modifier = Modifier.size(d.navIcon))
                                        Text(item.title, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                        key(tab) {
                            Column(
                                Modifier.widthIn(max = d.contentWidth).fillMaxWidth()
                                    .verticalScroll(rememberScrollState()).padding(d.padding),
                                verticalArrangement = Arrangement.spacedBy(d.section)
                            ) {
                                when (tab) {
                                    Tab.Server -> ServerScreen(model) { tabName = Tab.Config.name }
                                    Tab.Config -> ConfigScreen(model)
                                    Tab.Logs -> LogsScreen(model)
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
                                        Icon(item.icon, null, tint = if (item == tab) colors.primary else colors.onSurfaceVariant, modifier = Modifier.size(d.navIcon))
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
private fun Panel(title: String, icon: ImageVector, content: @Composable ColumnScope.() -> Unit) {
    val d = UiDimensions
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(d.padding), verticalArrangement = Arrangement.spacedBy(d.spacing)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(d.spacing)) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(d.icon))
                Text(title, style = MaterialTheme.typography.titleLarge)
            }
            content()
        }
    }
}

@Composable
private fun Note(text: String, warning: Boolean = false) {
    Text(text, style = MaterialTheme.typography.bodyMedium,
        color = if (warning) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun CopyButton(label: String, value: String, enabled: Boolean = true, sensitive: Boolean = false) {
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
    val running = model.status == ServerStatus.Running
    Panel("Server status", Icons.Default.Home) {
        Text(model.status.label, style = MaterialTheme.typography.headlineMedium,
            color = if (running) colors.secondary else colors.onSurface)
        if (running) Note("Local HTTP health server is accepting connections.")
        else if (model.status == ServerStatus.Stopped) Note("Start the server to enable local connections.")
        model.failure?.let { Note(it, true) }
        Button(
            onClick = { if (running) model.stop() else model.start() },
            enabled = running || (!model.busy && model.blockedReason == null),
            modifier = Modifier.fillMaxWidth().heightIn(min = d.touch),
            colors = if (running) ButtonDefaults.buttonColors(containerColor = colors.errorContainer, contentColor = colors.onErrorContainer)
            else ButtonDefaults.buttonColors(),
            contentPadding = d.buttonPadding
        ) {
            Icon(if (running) Icons.Default.Close else Icons.Default.PlayArrow, null)
            Spacer(Modifier.width(d.compact))
            Text(when (model.status) {
                ServerStatus.Running -> "Stop server"
                ServerStatus.Starting -> "Starting..."
                ServerStatus.Stopping -> "Stopping..."
                else -> "Start server"
            })
        }
        if (!model.busy) model.blockedReason?.let {
            Note(it, true)
            OutlinedButton(onClick = configure, modifier = Modifier.fillMaxWidth().heightIn(min = d.touch)) { Text("Configure server") }
        }
    }
    Panel("Server link", Icons.Default.Info) {
        Note(if (running) "Local endpoint" else "Endpoint inactive")
        Text(if (model.forwarding == Forwarding.Local) model.endpoint ?: "Invalid port" else "No active endpoint", style = MaterialTheme.typography.bodyLarge, color = colors.primary)
        CopyButton("Copy link", model.endpoint.orEmpty(), running)
        Note("HTTP health endpoint. MCP unavailable.")
    }
    Panel("Configuration", Icons.Default.Build) {
        Text("Forwarding: ${model.forwarding.label}", style = MaterialTheme.typography.titleMedium)
        Text("OAuth: ${if (model.oauth) "Enabled" else "Disabled"}", style = MaterialTheme.typography.bodyLarge)
        Note("Connections are restricted to this device.")
        OutlinedButton(onClick = configure, modifier = Modifier.fillMaxWidth().heightIn(min = d.touch)) { Text("Edit configuration") }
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
private fun SecretField(label: String, value: String, enabled: Boolean, change: (String) -> Unit) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value, onValueChange = change, label = { Text(label) }, singleLine = true,
        enabled = enabled, modifier = Modifier.fillMaxWidth(), textStyle = MaterialTheme.typography.bodyLarge,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
    )
    OutlinedButton(onClick = { visible = !visible }, modifier = Modifier.fillMaxWidth().heightIn(min = UiDimensions.touch)) {
        Text(if (visible) "Hide credential" else "Show credential")
    }
}

@Composable
private fun ConfigScreen(model: ServerModel) {
    val d = UiDimensions
    val editable = !model.busy
    Text("Configuration", style = MaterialTheme.typography.headlineSmall)
    if (!editable) Note("Stop the server before changing configuration.", true)
    Panel("Forwarding mode", Icons.Default.Build) {
        Choices(Forwarding.entries, model.forwarding, editable, { it.label }, model::changeForwarding)
        if (model.forwarding != Forwarding.Local) {
            val config = model.providers.getValue(model.forwarding)
            Note("Forwarding unavailable.", true)
            OutlinedTextField(
                value = config.url, onValueChange = model::changeProviderUrl,
                label = { Text(model.forwarding.urlLabel) }, singleLine = true,
                enabled = editable, modifier = Modifier.fillMaxWidth(), textStyle = MaterialTheme.typography.bodyLarge,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
            )
            if (model.forwarding == Forwarding.Ngrok) Note("Leave URL empty for an assigned endpoint.")
            model.forwarding.credentialLabel?.let { SecretField(it, config.credential, editable, model::changeCredential) }
            Note("Provider URLs and credentials are kept in memory only.")
        }
    }
    Panel("Authentication", Icons.Default.Lock) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("OAuth mode", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Switch(checked = model.oauth, onCheckedChange = model::changeOAuth, enabled = editable)
        }
        if (model.oauth) {
            Note("OAuth unavailable.", true)
            SecretField("Bearer OAuth code", model.bearer, editable, model::changeBearer)
            Text("${model.bearer.length} characters", style = MaterialTheme.typography.bodyMedium)
            Button(onClick = model::generateBearer, enabled = editable, modifier = Modifier.fillMaxWidth().heightIn(min = d.touch)) { Text("Generate random bearer") }
            CopyButton("Copy bearer", model.bearer, model.bearer.isNotEmpty(), sensitive = true)
            Note("Generated locally using secure randomness. Kept in memory only.")
        } else {
            Note("No authentication. Know who can access your server.", true)
        }
    }
    Panel("Server arguments", Icons.Default.Build) {
        Text("Host: 127.0.0.1", style = MaterialTheme.typography.bodyLarge)
        OutlinedTextField(
            value = model.port, onValueChange = model::changePort, label = { Text("Port") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true,
            enabled = editable, isError = model.portNumber == null,
            modifier = Modifier.fillMaxWidth(), textStyle = MaterialTheme.typography.bodyLarge,
            supportingText = if (model.portNumber == null) { { Text("Enter 1024–65535.") } } else null
        )
        Text("Log level", style = MaterialTheme.typography.titleMedium)
        Choices(LogLevel.entries, model.logLevel, editable, { it.label }, model::changeLevel)
        Text("Generated arguments", style = MaterialTheme.typography.titleMedium)
        Text(model.arguments, style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background, MaterialTheme.shapes.medium).padding(d.spacing))
        CopyButton("Copy arguments", model.arguments)
        Note("Configuration summary. Credentials are excluded.")
    }
}

@Composable
private fun LogsScreen(model: ServerModel) {
    Text("Developer logs", style = MaterialTheme.typography.headlineSmall)
    Panel("Runtime diagnostics", Icons.AutoMirrored.Filled.List) {
        if (model.logs.isEmpty()) Note("No logs.")
        model.logs.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
        CopyButton("Copy logs", model.logs.joinToString("\n"), model.logs.isNotEmpty())
        OutlinedButton(onClick = model::clearLogs, modifier = Modifier.fillMaxWidth().heightIn(min = UiDimensions.touch)) { Text("Clear logs") }
        Note("Last 200 entries. Credentials are excluded.")
    }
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
    Panel("UI size", Icons.Default.Settings) {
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
            ) { Text("−") }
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
    Panel("Appearance", Icons.Default.Settings) {
        Text("Color theme", style = MaterialTheme.typography.titleMedium)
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
        Text("Brightness", style = MaterialTheme.typography.titleMedium)
        Choices(Appearance.entries, model.appearance, label = { it.label }, choose = model::changeAppearance)
        OutlinedButton(
            onClick = model::resetAppearance,
            modifier = Modifier.fillMaxWidth().heightIn(min = d.touch),
        ) { Text("Restore default appearance") }
    }
    Panel("About", Icons.Default.Info) {
        Text("TFDroid · v0.1.0-dev", style = MaterialTheme.typography.bodyLarge)
        Note("Local HTTP server")
    }
}
