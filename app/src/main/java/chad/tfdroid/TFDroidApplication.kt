package chad.tfdroid

import android.app.Application

class TFDroidApplication : Application() {
    val model: ServerModel by lazy { ServerModel(this) }
}
