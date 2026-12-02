package chad.tfdroid.tools

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal const val MAX_VIBRATION_MS = 500
internal const val MAX_FLASHLIGHT_MS = 5_000
private val flashlightSlot = Mutex()

internal fun deviceVibrator(context: Context): Vibrator? =
    if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    else context.getSystemService(Vibrator::class.java)

internal fun vibrate(context: Context, duration: Int) = buildJsonObject {
    if (context.checkSelfPermission(Manifest.permission.VIBRATE) != PackageManager.PERMISSION_GRANTED) {
        throw ToolOperationException("Android vibration permission is required.", "permission_required")
    }
    checkNotNull(deviceVibrator(context)).vibrate(VibrationEffect.createOneShot(duration.toLong(), VibrationEffect.DEFAULT_AMPLITUDE))
    put("requested_duration_ms", duration)
}

internal fun mediaVolume(context: Context, level: Int? = null) = buildJsonObject {
    val audio = checkNotNull(context.getSystemService(AudioManager::class.java))
    val stream = AudioManager.STREAM_MUSIC
    val min = audio.getStreamMinVolume(stream)
    val max = audio.getStreamMaxVolume(stream)
    if (level != null) {
        if (audio.isVolumeFixed) throw ToolOperationException("Android reports fixed media volume.", "unavailable")
        if (level !in min..max) throw ToolOperationException("Provide level from $min through $max.", "invalid_arguments")
        audio.setStreamVolume(stream, level, 0)
    }
    put("level", audio.getStreamVolume(stream))
    put("min", min)
    put("max", max)
    put("fixed", audio.isVolumeFixed)
}

internal suspend fun pulseFlashlight(context: Context, duration: Int) {
    if (!flashlightSlot.tryLock()) throw ToolOperationException("A flashlight pulse is already running.")
    try {
        val manager = checkNotNull(context.getSystemService(CameraManager::class.java))
        val camera = manager.cameraIdList.firstOrNull {
            manager.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: throw ToolOperationException("No camera flashlight is available.")
        manager.setTorchMode(camera, true)
        try {
            delay(duration.toLong())
        } finally {
            manager.setTorchMode(camera, false)
        }
    } catch (e: CameraAccessException) {
        throw ToolOperationException("Android could not control the flashlight (camera error ${e.reason}).")
    } finally {
        flashlightSlot.unlock()
    }
}
