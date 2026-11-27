package chad.tfdroid

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class DeviceAdmin : DeviceAdminReceiver()

internal fun deviceAdminActivationIntent(context: Context): Intent =
    Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
        .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, ComponentName(context, DeviceAdmin::class.java))

internal data class ManagementStatus(
    val deviceOwner: Boolean,
    val profileOwner: Boolean,
    val adminActive: Boolean,
) {
    val label: String get() = when {
        deviceOwner -> "Device Owner"
        profileOwner -> "Profile Owner"
        adminActive -> "Device admin"
        else -> "Standard application"
    }
    fun json() = buildJsonObject {
        put("mode", label)
        put("device_owner", deviceOwner)
        put("profile_owner", profileOwner)
        put("admin_active", adminActive)
    }
}

internal fun managementStatus(context: Context): ManagementStatus {
    val policy = context.getSystemService(DevicePolicyManager::class.java)
    return ManagementStatus(
        deviceOwner = policy?.isDeviceOwnerApp(context.packageName) == true,
        profileOwner = policy?.isProfileOwnerApp(context.packageName) == true,
        adminActive = policy?.isAdminActive(ComponentName(context, DeviceAdmin::class.java)) == true,
    )
}
