package chad.tfdroid.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import chad.tfdroid.R
import chad.tfdroid.ServerModel
import chad.tfdroid.tools.*

@Composable
internal fun ToolsPanel(model: ServerModel) {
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
    val enabled = implemented.sumOf { if (it.enabled) it.toolNames.size else 0 }
    val executable = implemented.sumOf { it.executableTools.size }
    val keys = listOf("backend", "families", "admin", "permissions", "runtime", "standard", "unavailable") +
        states.map { it.capability.name }
    var opened by rememberSaveable { mutableStateOf(arrayListOf("families")) }
    var query by rememberSaveable { mutableStateOf("") }
    fun toggle(id: String) {
        opened = ArrayList(if (id in opened) opened.filterNot { it == id } else opened + id)
    }
    Text("Tools", style = MaterialTheme.typography.headlineSmall)
    Note("Total registered tools: ${registeredToolNames.size}")
    Note("Enabled tools: $enabled")
    val anonymous = model.anonymousExecutableCount
    Note(if (anonymous == null) "Currently executable tools: $executable"
        else "Currently executable tools: $anonymous anonymous / $executable authenticated")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(d.compact)) {
        OutlinedButton(onClick = { opened = ArrayList(keys) }, modifier = Modifier.weight(1f)) {
            Text("Expand all")
        }
        OutlinedButton(onClick = { opened = arrayListOf() }, modifier = Modifier.weight(1f)) {
            Text("Collapse all")
        }
    }
    ExpandablePanel("Shell backend", model.shellBackend.label, R.drawable.ic_terminal,
        expanded = "backend" in opened, onExpand = { toggle("backend") }) {
        for (backend in ShellBackend.entries) {
            val selected = model.shellBackend == backend
            val available = backend.available
            Row(Modifier.fillMaxWidth().heightIn(min = d.touch)
                .selectable(selected, enabled = available, role = Role.RadioButton,
                    onClick = { model.changeShellBackend(backend) }),
                verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = selected, onClick = null, enabled = available)
                Column(Modifier.weight(1f)) {
                    Text(backend.label, style = MaterialTheme.typography.bodyLarge)
                    Note(backend.status)
                }
            }
        }
        model.shellBackend.interpreter?.let { Note("Interpreter: $it") }
        Note("Timeout: 1-$MAX_SHELL_TIMEOUT seconds (default $DEFAULT_SHELL_TIMEOUT)")
        Note("Output: ${MAX_SHELL_OUTPUT / 1024} KiB per stream, one command at a time")
    }
    ExpandablePanel("Capabilities", "${implemented.count { it.available }} of ${implemented.size} families available", R.drawable.ic_network,
        expanded = "families" in opened, onExpand = { toggle("families") }) {
        implemented.forEach { state ->
            key(state.capability.name) {
                ExpandablePanel(state.capability.label, "${state.status} - ${state.executableTools.size} of ${state.toolNames.size} executable",
                    capabilityIcon(state.capability), expanded = state.capability.name in opened,
                    onExpand = { toggle(state.capability.name) }, headerAction = { CapabilitySwitch(state, model) }) {
                    state.toolNames.forEach { name ->
                        Note(if (name in state.executableTools) name else "$name - unavailable")
                    }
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
        Note("Management status is available when Device policy is enabled. Additional tools require OAuth and applicable Android grants.")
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
        modifier = Modifier.semantics { stateDescription = "${if (state.enabled) "Enabled" else "Disabled"}, ${state.executableTools.size} tools executable" })
}

private fun capabilityIcon(capability: Capability): Int = when (capability) {
    Capability.Battery -> R.drawable.ic_battery
    Capability.Device -> R.drawable.ic_device
    Capability.Sensors -> R.drawable.ic_sensor
    Capability.Policy -> R.drawable.ic_shield
    Capability.Shell -> R.drawable.ic_terminal
    Capability.Diagnostics -> R.drawable.ic_chart
    else -> R.drawable.ic_network
}
