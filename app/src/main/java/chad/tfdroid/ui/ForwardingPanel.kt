package chad.tfdroid.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import chad.tfdroid.R
import chad.tfdroid.forwarding.Forwarding
import chad.tfdroid.forwarding.ForwardingController
import chad.tfdroid.forwarding.ForwardingStatus

@Composable
internal fun ForwardingPanel(tunnel: ForwardingController, connect: () -> Unit) {
    val config = tunnel.config
    val groxSelected = config.provider == Forwarding.Ngrok
    ExpandablePanel("Forwarding", tunnel.status.label, R.drawable.ic_network, initiallyOpen = groxSelected) {
        Selector("Provider", Forwarding.entries, config.provider, name = { it.label }, choose = config::changeProvider)
        if (groxSelected) {
            OutlinedTextField(
                value = config.grox.url, onValueChange = config::changeUrl,
                label = { Text("Grox HTTPS URL") }, singleLine = true,
                modifier = Modifier.fillMaxWidth(), textStyle = MaterialTheme.typography.bodyLarge,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
            SecretField("ngrok authtoken", config.grox.credential, config::changeCredential)
            OutlinedButton(
                onClick = config::saveGrox, enabled = config.isValid && !config.isSaved,
                modifier = Modifier.fillMaxWidth().heightIn(min = UiDimensions.touch),
            ) { Text(if (config.isSaved && config.isValid) "Grox settings saved" else "Save Grox settings") }
            if (!tunnel.available) PanelError("Grox is unavailable on this build.")
            config.error?.let { PanelError(it) }
        }
        tunnel.activeOrigin?.let { Note("Active Grox URL: $it") }
        if (tunnel.pendingChanges) Note("Configured forwarding settings apply on the next connection.")
        tunnel.progress?.let { Note(it) }
        tunnel.error?.let { PanelError(it) }

        val modifier = Modifier.fillMaxWidth().heightIn(min = UiDimensions.touch)
        when (tunnel.status) {
            ForwardingStatus.Connected, ForwardingStatus.Connecting ->
                OutlinedButton(onClick = tunnel::disconnect, modifier = modifier) { Text("Disconnect Grox") }
            ForwardingStatus.Inactive, ForwardingStatus.Error -> if (groxSelected) {
                Button(onClick = connect, modifier = modifier) { Text("Connect Grox") }
            }
            ForwardingStatus.Disconnecting -> Unit
        }
    }
}
