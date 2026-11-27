package chad.tfdroid

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.runtime.LaunchedEffect
import chad.tfdroid.ui.Appearance
import chad.tfdroid.ui.ServerApp
import chad.tfdroid.ui.TFDroidTheme

class MainActivity : ComponentActivity() {
    override fun onResume() {
        super.onResume()
        (application as TFDroidApplication).model.refreshCapabilities()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val model = (application as TFDroidApplication).model
        setContent {
            TFDroidTheme(model.palette, model.appearance, model.uiScale) {
                LaunchedEffect(model.appearance) {
                    val style = if (model.appearance == Appearance.Dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                        else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                }
                ServerApp(model)
            }
        }
    }
}
