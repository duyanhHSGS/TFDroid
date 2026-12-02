package chad.tfdroid.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import chad.tfdroid.R
import chad.tfdroid.auth.AuthConfig
import chad.tfdroid.auth.AuthMode

@Composable
internal fun AuthPanel(auth: AuthConfig, apply: () -> Unit) {
    val active = auth.activeMode
    ExpandablePanel(
        "Authentication", active?.label ?: "Pending application", R.drawable.ic_shield,
        initiallyOpen = auth.mode != AuthMode.None,
    ) {
        Selector("Configured mode", AuthMode.entries, auth.mode, name = { it.label }, choose = auth::changeMode)
        if (auth.mode != AuthMode.None) {
            val modifier = Modifier.fillMaxWidth().heightIn(min = UiDimensions.touch)
            SecretField("Bearer token", auth.bearer, auth::changeBearer)
            OutlinedButton(onClick = auth::generateBearer, modifier = modifier) { Text("Generate bearer") }
            OutlinedButton(onClick = auth::saveBearer, enabled = auth.bearerValid && !auth.bearerSaved,
                modifier = modifier) { Text(if (auth.bearerValid && auth.bearerSaved) "Bearer saved" else "Save bearer") }
            CopyButton("Copy bearer", auth.bearer, auth.bearer.isNotEmpty(), sensitive = true)
            auth.error?.let { PanelError(it) }
        }
        auth.validationError?.let { PanelError(it) }
        Button(
            onClick = apply, enabled = auth.pendingChanges && auth.validationError == null,
            modifier = Modifier.fillMaxWidth().heightIn(min = UiDimensions.touch),
        ) { Text("Apply authentication") }
    }
}
