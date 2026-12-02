package chad.tfdroid.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import chad.tfdroid.R
import chad.tfdroid.listener.ListenerController
import chad.tfdroid.listener.ListenerStatus

@Composable
internal fun ListenerPanel(
    listener: ListenerController,
    canStart: Boolean,
    start: () -> Unit,
    stop: () -> Unit,
) {
    val config = listener.config
    val status = listener.status
    val canStop = status == ListenerStatus.Starting || status == ListenerStatus.Running
    val active = listener.activeAddress
    ExpandablePanel("Listener", status.label, R.drawable.ic_server, initiallyOpen = true) {
        OutlinedTextField(
            value = config.host, onValueChange = config::changeHost, label = { Text("Bind host") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), singleLine = true,
            isError = config.hostName == null,
            modifier = Modifier.fillMaxWidth(), textStyle = MaterialTheme.typography.bodyLarge,
        )
        OutlinedTextField(
            value = config.port, onValueChange = config::changePort, label = { Text("Port") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true,
            isError = config.portNumber == null,
            modifier = Modifier.fillMaxWidth(), textStyle = MaterialTheme.typography.bodyLarge,
        )
        config.validationError?.let { PanelError(it) }
        listener.error?.let { PanelError(it) }
        if (active != null) {
            Note("Active bind: ${active.authority}")
            if (active != config.address) Note("Configured address applies on next start.")
        }
        Button(
            onClick = if (canStop) stop else start,
            enabled = canStop || (!listener.inProgress && canStart),
            modifier = Modifier.fillMaxWidth().heightIn(min = UiDimensions.touch),
        ) {
            Text(when (status) {
                ListenerStatus.Starting -> "Cancel start"
                ListenerStatus.Running -> "Stop listener"
                ListenerStatus.Stopping -> "Stopping..."
                else -> "Start listener"
            })
        }
    }
}
