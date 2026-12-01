package chad.tfdroid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.Manifest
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
                                    Tab.Tools -> CapabilitiesScreen(model)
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
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    val starting = model.status == ServerStatus.Starting
    val started = model.startedAt
    var elapsed by remember(started) { mutableLongStateOf(0L) }
    LaunchedEffect(started) {
        if (started != null) while (true) {
            elapsed = (SystemClock.elapsedRealtime() - started).coerceAtLeast(0) / 1000
            delay(1000)
        }
    }
    val uptime = if (started == null) "-" else String.format(Locale.ROOT, "%02d:%02d:%02d", elapsed / 3600, elapsed / 60 % 60, elapsed % 60)
    ExpandablePanel("Server status", model.status.label, R.drawable.ic_server, initiallyOpen = true, footer = {
        Button(
            onClick = { if (running || starting) model.stop() else model.start() },
            enabled = running || starting || (!model.busy && model.blockedReason == null),
            modifier = Modifier.fillMaxWidth().heightIn(min = d.touch),
            colors = if (running) ButtonDefaults.buttonColors(containerColor = colors.errorContainer, contentColor = colors.onErrorContainer)
                else ButtonDefaults.buttonColors(),
            contentPadding = d.buttonPadding
        ) {
            Icon(if (running || starting) Icons.Default.Close else Icons.Default.PlayArrow, null)
            Spacer(Modifier.width(d.compact))
            Text(when (model.status) {
                ServerStatus.Running -> "Stop server"
                ServerStatus.Starting -> "Cancel start"
                ServerStatus.Stopping -> "Stopping..."
                else -> "Start server"
            })
        }
    }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(d.spacing)) {
            Box(Modifier.size(d.compact).background(
                when (model.status) {
                    ServerStatus.Running -> colors.secondary
                    ServerStatus.Error -> colors.error
                    ServerStatus.Starting, ServerStatus.Stopping -> colors.tertiary
                    else -> colors.onSurfaceVariant
                }, MaterialTheme.shapes.small))
            Text(model.status.label, style = MaterialTheme.typography.headlineMedium,
                color = if (running) colors.secondary else colors.onSurface)
        }
        model.failure?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.error)
        }
        if (starting) model.startingMessage?.let { Note(it) }
        if (!model.busy) model.blockedReason?.let { Note(it) }
        ExpandablePanel("Runtime metrics", "$uptime - ${model.requests} requests", R.drawable.ic_chart, initiallyOpen = true) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                if (maxWidth >= d.paletteGridWidth) {
                    Row(horizontalArrangement = Arrangement.spacedBy(d.compact)) {
                        Metric("Uptime", uptime, Modifier.weight(1f))
                        Metric("Requests", model.requests.toString(), Modifier.weight(1f))
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(d.compact)) {
                        Metric("Uptime", uptime, Modifier.fillMaxWidth())
                        Metric("Requests", model.requests.toString(), Modifier.fillMaxWidth())
                    }
                }
            }
        }

    }
    ExpandablePanel("Connection", model.endpoint ?: "Endpoint inactive", R.drawable.ic_link, initiallyOpen = true) {
        val endpoint = model.endpoint
        if (endpoint == null) Note("Endpoint inactive")
        else {
            val label = if (model.authMode == AuthMode.OAuth) "Bearer OAuth" else "No auth"
            Note(label)
            Text(endpoint, style = MaterialTheme.typography.bodyLarge, color = colors.primary)
            CopyButton(if (model.authMode == AuthMode.OAuth) "Copy OAuth link" else "Copy no-auth link", endpoint, running)
        }
        HorizontalDivider()
        Text("Forwarding: ${model.forwarding.label}", style = MaterialTheme.typography.bodyLarge)
        Text("Authentication: ${model.authMode.label}", style = MaterialTheme.typography.bodyLarge)
        Note("Management: ${model.management.label}")
        if (model.authMode == AuthMode.Both && endpoint != null) {
            model.oauthEndpoint?.let { url ->
                Note("Bearer OAuth")
                Text(url, style = MaterialTheme.typography.bodyLarge, color = colors.primary)
                CopyButton("Copy OAuth link", url, running)
            }
        }
        Note("MCP over Streamable HTTP")
        model.activeListener?.let { Note("Listener: $it") }
        if (model.pendingAddressChange) Note("Address changes apply on next start.")
        model.healthEndpoint?.let { Note("Health: $it") }
        OutlinedButton(onClick = configure, modifier = Modifier.fillMaxWidth().heightIn(min = d.touch)) { Text("Edit configuration") }
    }
    if (model.developerMode) ExpandablePanel("Runtime diagnostics", "${model.requests} responses", R.drawable.ic_chart) {
        Text("HTTP 200: ${model.successfulRequests}")
        Text("HTTP 404: ${model.notFoundRequests}")
        Text("Other responses: ${model.requests - model.successfulRequests - model.notFoundRequests}")
        Text("Listener: ${if (running) model.activeListener else "Inactive"}")
        Text("Android API: ${android.os.Build.VERSION.SDK_INT}")
        Text("Process ID: ${android.os.Process.myPid()}")
        Text("Internet permission: ${if (LocalContext.current.checkSelfPermission(android.Manifest.permission.INTERNET) == android.content.pm.PackageManager.PERMISSION_GRANTED) "Granted" else "Denied"}")
        Note("Counters represent completed HTTP responses in the most recent server session.")
    }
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
private fun ExpandablePanel(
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
private fun <T> Selector(label: String, values: List<T>, selected: T, enabled: Boolean = true, name: (T) -> String, choose: (T) -> Unit) {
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
private fun SecretField(label: String, value: String, enabled: Boolean, change: (String) -> Unit) {
    var visible by remember(label) { mutableStateOf(false) }
    OutlinedTextField(
        value = value, onValueChange = change, label = { Text(label) }, singleLine = true,
        readOnly = !enabled, modifier = Modifier.fillMaxWidth(), textStyle = MaterialTheme.typography.bodyLarge,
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
    val d = UiDimensions
    val editable = !model.busy
    val ngrok = model.forwarding == Forwarding.Ngrok
    Text("Configuration", style = MaterialTheme.typography.headlineSmall)
    if (!editable) Note("Host and port changes apply on next start.")
    ExpandablePanel("Forwarding", model.forwarding.label, R.drawable.ic_network, initiallyOpen = true) {
        Selector("Forwarding mode", Forwarding.entries, model.forwarding, editable, { it.label }, model::changeForwarding)
        if (model.forwarding != Forwarding.Local) {
            val config = model.providers.getValue(model.forwarding)
            if (!ngrok || !model.ngrokAvailable) Note("Forwarding unavailable.")
            OutlinedTextField(
                value = config.url, onValueChange = model::changeProviderUrl,
                label = { Text(model.forwarding.urlLabel) }, singleLine = true,
                enabled = editable, modifier = Modifier.fillMaxWidth(), textStyle = MaterialTheme.typography.bodyLarge,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
            )
            model.forwarding.credentialLabel?.let { SecretField(it, config.credential, editable, model::changeCredential) }
            if (ngrok) {
                model.ngrokCredentialError?.let { Note(it) }
                OutlinedButton(
                    onClick = model::saveNgrok,
                    enabled = editable && model.ngrokValid && !model.ngrokSaved,
                    modifier = Modifier.fillMaxWidth().heightIn(min = d.touch),
                ) { Text(if (model.ngrokSaved && model.ngrokValid) "Grox settings saved" else "Save Grox settings") }
            } else Note("Provider URLs and credentials are kept in memory only.")
        }
    }
    ExpandablePanel("Authentication", model.authMode.label, R.drawable.ic_shield, initiallyOpen = model.authMode != AuthMode.None) {
        Selector("Authentication mode", AuthMode.entries, model.authMode, editable, { it.label }, model::changeAuthMode)
        if (model.authMode != AuthMode.None) {
            model.oauthOrigin?.let { Note("OAuth origin: $it") }
            SecretField("Bearer token", model.bearer, editable, model::changeBearer)
            Note("${model.bearer.length} characters - ${if (model.bearerSaved && model.bearerValid) "Saved" else "Not saved"}")
            model.credentialError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            Button(onClick = model::generateBearer, enabled = editable, modifier = Modifier.fillMaxWidth().heightIn(min = d.touch)) {
                Text("Generate bearer")
            }
            OutlinedButton(onClick = model::saveBearer, enabled = editable && model.bearerValid && !model.bearerSaved,
                modifier = Modifier.fillMaxWidth().heightIn(min = d.touch)) { Text("Save bearer") }
            CopyButton("Copy bearer", model.bearer, model.bearer.isNotEmpty(), sensitive = true)
            Note("Bearer lifetime: Permanent")
            Note("OAuth lifetime: 10 years")
            model.oauthEndpoint?.let { Note("OAuth: $it") }
            if (model.authMode == AuthMode.Both) model.oauthOrigin?.let { Note("No auth: $it/mcp") }
        }
    }
    ExpandablePanel("Listener", "${if (ngrok) "127.0.0.1" else model.host} - Port ${model.port}", R.drawable.ic_tune) {
        if (ngrok) Note("Grox forwards to 127.0.0.1.") else
        OutlinedTextField(
            value = model.host, onValueChange = model::changeHost, label = { Text("Host") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), singleLine = true,
            isError = model.hostName == null,
            modifier = Modifier.fillMaxWidth(), textStyle = MaterialTheme.typography.bodyLarge,
            supportingText = if (model.hostName == null) { { Text("Enter a valid host address.") } } else null
        )
        OutlinedTextField(
            value = model.port, onValueChange = model::changePort, label = { Text("Port") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true,
            isError = model.portNumber == null,
            modifier = Modifier.fillMaxWidth(), textStyle = MaterialTheme.typography.bodyLarge,
            supportingText = if (model.portNumber == null) { { Text("Enter 1024-65535.") } } else null
        )
        Selector("Log level", LogLevel.entries, model.logLevel, editable, { it.label }, model::changeLevel)
        model.configuredEndpoint?.let { Note("Endpoint: $it") }
        if (model.pendingAddressChange) Note("Address changes apply on next start.")
    }
    ExpandablePanel("Server arguments", model.logLevel.label, R.drawable.ic_terminal) {
        Text(model.arguments, style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background, MaterialTheme.shapes.medium).padding(d.spacing))
        CopyButton("Copy arguments", model.arguments)
        Note("Configuration summary. Credentials are excluded.")
    }
}

@Composable
private fun CapabilitiesScreen(model: ServerModel) {
    val context = LocalContext.current
    val d = UiDimensions
    var permissionRevision by remember { mutableIntStateOf(0) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) permissionRevision++
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permissionRevision++
        model.refreshCapabilities()
    }
    val adminLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        permissionRevision++
        model.refreshCapabilities()
    }
    // Observe refreshed capability snapshots after system permission screens return.
    val states = model.capabilityStates
    val permissionRows = remember(permissionRevision, states) {
        RuntimePermission.entries.map { Triple(it, it.status(context), it.needsRequest(context)) }
    }
    val pending = permissionRows.filter { it.third }.flatMap { it.first.permissions }.distinct()
    val implemented = states.filter { it.capability.implemented }
    val unavailable = states.filterNot { it.capability.implemented }
    val shell = implemented.first { it.capability == Capability.Shell }
    val others = implemented.filterNot { it.capability == Capability.Shell }
    val available = implemented.filter { it.available }
    val keys = listOf("shell", "execution", "privilege", "advanced", "identity",
        "other", "admin", "permissions", "runtime", "standard", "unavailable") +
        states.filterNot { it.capability == Capability.Shell }.map { it.capability.name }
    var opened by rememberSaveable { mutableStateOf(arrayListOf("shell")) }
    var query by rememberSaveable { mutableStateOf("") }
    fun toggle(id: String) {
        opened = ArrayList(if (id in opened) opened.filterNot { it == id } else opened + id)
    }
    Text("Capabilities", style = MaterialTheme.typography.headlineSmall)
    Note("${available.size} of ${implemented.size} families / ${available.sumOf { it.toolNames.size }} of ${implemented.sumOf { it.toolNames.size }} tools enabled")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(d.compact)) {
        OutlinedButton(onClick = { opened = ArrayList(keys) }, modifier = Modifier.weight(1f)) {
            Text("Expand all")
        }
        OutlinedButton(onClick = { opened = arrayListOf() }, modifier = Modifier.weight(1f)) {
            Text("Collapse all")
        }
    }
    ExpandablePanel("Application shell", "${shell.status} - MTN", R.drawable.ic_terminal,
        expanded = "shell" in opened, onExpand = { toggle("shell") },
        headerAction = { CapabilitySwitch(shell, model) }) {
        Text("run_terminal", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Note("Native Android - /system/bin/sh")
        ExpandablePanel("Execution", "Native Android", R.drawable.ic_terminal,
            expanded = "execution" in opened, onExpand = { toggle("execution") }) {
            Note("Backend: Native Android")
            OutlinedTextField(value = "/system/bin/sh", onValueChange = {}, readOnly = true,
                label = { Text("Interpreter") }, modifier = Modifier.fillMaxWidth())
        }
        ExpandablePanel("Privilege", "MTN - Application sandbox", R.drawable.ic_shield,
            expanded = "privilege" in opened, onExpand = { toggle("privilege") }) {
            for ((label, supported) in listOf("MTN - Application" to true, "HTN - System shell" to false, "CHAD - Root" to false)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = supported, onClick = null, enabled = supported)
                    Column(Modifier.weight(1f)) {
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                        Note(if (supported) "Available" else "Unavailable")
                    }
                }
            }
            Note("Management: ${model.management.label}")
        }
        ExpandablePanel("Advanced", "30s - 64 KiB per stream", R.drawable.ic_tune,
            expanded = "advanced" in opened, onExpand = { toggle("advanced") }) {
            Note("Default timeout: 30 seconds")
            Note("Timeout range: 1-60 seconds")
            Note("Working directory: ${context.filesDir.absolutePath}")
            Note("Output limit: 64 KiB per stream")
            Note("Concurrent commands: 1")
            Note("Authentication: Bearer OAuth only")
        }
        ExpandablePanel("Runtime identity", "UID ${android.os.Process.myUid()}", R.drawable.ic_shield,
            expanded = "identity" in opened, onExpand = { toggle("identity") }) {
            Note("Application UID: ${android.os.Process.myUid()}")
            Note("Android API: ${Build.VERSION.SDK_INT}")
            Note("Execution: App sandbox")
            Note("Root backend: Unavailable")
            Note("ADB backend: Unavailable")
        }
    }
    ExpandablePanel("Other tool families", "${others.count { it.available }} of ${others.size} enabled", R.drawable.ic_network,
        expanded = "other" in opened, onExpand = { toggle("other") }) {
        others.forEach { state ->
            key(state.capability.name) {
                ExpandablePanel(state.capability.label, "${state.status} - ${state.toolNames.size} tools",
                    capabilityIcon(state.capability), expanded = state.capability.name in opened,
                    onExpand = { toggle(state.capability.name) }, headerAction = { CapabilitySwitch(state, model) }) {
                    state.toolNames.forEach { Note(it) }
                    Note("Access: ${state.capability.access}")
                    if (state.permissionStatus != "Not required") Note("Permission: ${state.permissionStatus}")
                }
            }
        }
    }
    ExpandablePanel("Device administration", model.management.label, R.drawable.ic_shield,
        expanded = "admin" in opened, onExpand = { toggle("admin") }) {
        Text(model.management.label, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
        Note("Device Owner: ${if (model.management.deviceOwner) "Active" else "Inactive"}")
        Note("Profile Owner: ${if (model.management.profileOwner) "Active" else "Inactive"}")
        Note("Device admin: ${if (model.management.adminActive) "Active" else "Inactive"}")
        Note("Policy access: Status only")
        if (!model.management.adminActive) {
            OutlinedButton(onClick = { adminLauncher.launch(deviceAdminActivationIntent(context)) },
                modifier = Modifier.fillMaxWidth().heightIn(min = d.touch)) {
                Text("Activate device admin")
            }
        }
        OutlinedButton(onClick = { permissionRevision++; model.refreshCapabilities() }, modifier = Modifier.fillMaxWidth().heightIn(min = d.touch)) {
            Text("Refresh status")
        }
    }
    ExpandablePanel("Permissions", "Runtime and standard access", R.drawable.ic_tune,
        expanded = "permissions" in opened, onExpand = { toggle("permissions") }) {
        ExpandablePanel("Runtime permissions", "${permissionRows.size} groups", R.drawable.ic_shield,
            expanded = "runtime" in opened, onExpand = { toggle("runtime") }) {
            permissionRows.forEach { (group, status, needsRequest) ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(d.spacing)) {
                    Column(Modifier.weight(1f)) {
                        Text(group.label, style = MaterialTheme.typography.titleMedium)
                        Note(status)
                    }
                    if (needsRequest) {
                        OutlinedButton(onClick = { permissionLauncher.launch(group.permissions.toTypedArray()) },
                            modifier = Modifier.heightIn(min = d.touch)) { Text("Grant") }
                    } else if (group == RuntimePermission.Bluetooth && status == "Location needed for scanning") {
                        OutlinedButton(onClick = { permissionLauncher.launch(RuntimePermission.Location.permissions.toTypedArray()) },
                            modifier = Modifier.heightIn(min = d.touch)) { Text("Grant") }
                    }
                }
            }
            if (pending.isNotEmpty()) {
                Button(onClick = { permissionLauncher.launch(pending.toTypedArray()) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = d.touch)) {
                    Text("Request permissions")
                }
            }
        }
        ExpandablePanel("Standard permissions", "4 groups", R.drawable.ic_tune,
            expanded = "standard" in opened, onExpand = { toggle("standard") }) {
            for ((label, names) in listOf(
                "Internet" to listOf(Manifest.permission.INTERNET),
                "Network and Wi-Fi" to listOf(Manifest.permission.ACCESS_NETWORK_STATE, Manifest.permission.ACCESS_WIFI_STATE),
                "Vibration" to listOf(Manifest.permission.VIBRATE),
                "Audio controls" to listOf(Manifest.permission.MODIFY_AUDIO_SETTINGS),
            )) {
                Note("$label: ${if (names.all { permissionGranted(context, it) }) "Granted" else "Not granted"}")
            }
        }
        OutlinedButton(onClick = {
            adminLauncher.launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        }, modifier = Modifier.fillMaxWidth().heightIn(min = d.touch)) { Text("App permissions") }
    }

    ExpandablePanel("Not implemented", "${unavailable.size} unavailable families", R.drawable.ic_network,
        expanded = "unavailable" in opened, onExpand = { toggle("unavailable") }) {
        OutlinedTextField(value = query, onValueChange = { query = it }, label = { Text("Filter capabilities") },
            singleLine = true, modifier = Modifier.fillMaxWidth())
        unavailable.filter { it.capability.label.contains(query, ignoreCase = true) }.forEach { state ->
            key(state.capability.name) {
                ExpandablePanel(state.capability.label, state.status, capabilityIcon(state.capability),
                    expanded = state.capability.name in opened, onExpand = { toggle(state.capability.name) }) {
                    Note("MCP tools: 0")
                    Note("Access: ${state.capability.access}")
                    if (state.permissionStatus != "Not required") Note("Permission: ${state.permissionStatus}")
                }
            }
        }
    }
}

@Composable
private fun CapabilitySwitch(state: CapabilityState, model: ServerModel) {
    Switch(checked = state.enabled, onCheckedChange = { model.changeCapability(state.capability, it) },
        enabled = state.hardwareAvailable != false &&
            (state.capability != Capability.Shell || state.permissionStatus == "App sandbox"))
}

private fun capabilityIcon(capability: Capability): Int = when (capability) {
    Capability.Battery -> R.drawable.ic_battery
    Capability.Device -> R.drawable.ic_device
    Capability.Sensors -> R.drawable.ic_sensor
    Capability.Policy -> R.drawable.ic_shield
    Capability.Diagnostics -> R.drawable.ic_chart
    else -> R.drawable.ic_network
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
    ExpandablePanel("About", "TFDroid v0.1.2-dev", R.drawable.ic_server) {
        Text("TFDroid - v0.1.2-dev", style = MaterialTheme.typography.bodyLarge)
        Note("Local MCP server")
    }
}
