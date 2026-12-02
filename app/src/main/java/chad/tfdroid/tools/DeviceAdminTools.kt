package chad.tfdroid.tools

import android.app.KeyguardManager
import chad.tfdroid.DeviceAdmin
import android.app.admin.DeviceAdminInfo
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build
import android.os.UserManager
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.*

internal class DeviceAdminToolException(message: String, val code: String = "admin_access_required") : RuntimeException(message)

internal class DeviceAdminControls(private val context: Context) {
    private val component = ComponentName(context, DeviceAdmin::class.java)
    private val policy get() = checkNotNull(context.getSystemService(DevicePolicyManager::class.java))

    fun hasPolicy(id: Int): Boolean =
        policy.isAdminActive(component) && policy.hasGrantedPolicy(component, id)

    fun canDeactivate(): Boolean = managementStatus(context).let {
        it.adminActive && !it.deviceOwner && !it.profileOwner
    }

    fun canWipe(): Boolean = hasPolicy(DeviceAdminInfo.USES_POLICY_WIPE_DATA) &&
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
            policy.isDeviceOwnerApp(context.packageName) ||
            context.getSystemService(UserManager::class.java)?.isSystemUser == false)

    private fun requirePolicy(id: Int, tag: String) {
        if (!hasPolicy(id)) throw DeviceAdminToolException("TFDroid does not have the $tag policy grant.")
    }

    fun policies(): JsonObject {
        val receiver = ResolveInfo().apply {
            activityInfo = context.packageManager.getReceiverInfo(component, PackageManager.GET_META_DATA)
        }
        val info = DeviceAdminInfo(context, receiver)
        return buildJsonObject {
            putJsonArray("policies") {
                for (id in legacyPolicyIds) {
                    val declared = info.usesPolicy(id)
                    add(buildJsonObject {
                        put("policy", info.getTagForPolicy(id))
                        put("declared", declared)
                        put("granted", declared && hasPolicy(id))
                    })
                }
            }
        }
    }

    fun security(): JsonObject {
        val keyguard = checkNotNull(context.getSystemService(KeyguardManager::class.java))
        return buildJsonObject {
            put("device_secure", keyguard.isDeviceSecure)
            put("device_locked", keyguard.isDeviceLocked)
            put("keyguard_locked", keyguard.isKeyguardLocked)
            put("storage_encryption_status", policy.storageEncryptionStatus)
        }
    }

    fun activeAdmins() = buildJsonObject {
        putJsonArray("active_admins") {
            policy.activeAdmins.orEmpty().forEach { add(it.flattenToShortString()) }
        }
    }

    fun lockTimeout() = buildJsonObject {
        put("effective_timeout_ms", policy.getMaximumTimeToLock(null))
        put("tfdroid_timeout_ms", policy.getMaximumTimeToLock(component))
    }

    fun setLockTimeout(timeoutMs: Long): JsonObject {
        requirePolicy(DeviceAdminInfo.USES_POLICY_FORCE_LOCK, "force-lock")
        policy.setMaximumTimeToLock(component, timeoutMs)
        return lockTimeout()
    }

    fun lockNow(): JsonObject {
        requirePolicy(DeviceAdminInfo.USES_POLICY_FORCE_LOCK, "force-lock")
        policy.lockNow()
        return requested()
    }

    fun failedUnlockAttempts(): JsonObject {
        requirePolicy(DeviceAdminInfo.USES_POLICY_WATCH_LOGIN, "watch-login")
        return buildJsonObject { put("failed_unlock_attempts", policy.currentFailedPasswordAttempts) }
    }

    fun wipeThreshold() = buildJsonObject {
        put("effective_attempts", policy.getMaximumFailedPasswordsForWipe(null))
        put("tfdroid_attempts", policy.getMaximumFailedPasswordsForWipe(component))
    }

    fun setWipeThreshold(attempts: Int): JsonObject {
        requirePolicy(DeviceAdminInfo.USES_POLICY_WATCH_LOGIN, "watch-login")
        requirePolicy(DeviceAdminInfo.USES_POLICY_WIPE_DATA, "wipe-data")
        policy.setMaximumFailedPasswordsForWipe(component, attempts)
        return wipeThreshold()
    }

    fun deactivate(): JsonObject {
        val status = managementStatus(context)
        if (status.deviceOwner || status.profileOwner) {
            throw DeviceAdminToolException("Android cannot remove an owner through legacy admin deactivation.")
        }
        if (!status.adminActive) return buildJsonObject { put("requested", false) }
        policy.removeActiveAdmin(component)
        return requested()
    }

    fun wipeData(): JsonObject {
        requirePolicy(DeviceAdminInfo.USES_POLICY_WIPE_DATA, "wipe-data")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            policy.isDeviceOwnerApp(context.packageName)
        ) {
            policy.wipeDevice(0)
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                checkNotNull(context.getSystemService(UserManager::class.java)).isSystemUser
            ) {
                throw DeviceAdminToolException("Factory reset on this Android version requires Device Owner.")
            }
            policy.wipeData(0)
        }
        return requested()
    }

    private fun requested() = buildJsonObject { put("requested", true) }
}

private val legacyPolicyIds = listOf(
    DeviceAdminInfo.USES_POLICY_FORCE_LOCK,
    DeviceAdminInfo.USES_POLICY_WATCH_LOGIN,
    DeviceAdminInfo.USES_POLICY_WIPE_DATA,
    DeviceAdminInfo.USES_POLICY_RESET_PASSWORD,
    DeviceAdminInfo.USES_POLICY_LIMIT_PASSWORD,
    DeviceAdminInfo.USES_POLICY_EXPIRE_PASSWORD,
    DeviceAdminInfo.USES_POLICY_DISABLE_CAMERA,
    DeviceAdminInfo.USES_POLICY_DISABLE_KEYGUARD_FEATURES,
    DeviceAdminInfo.USES_ENCRYPTED_STORAGE,
)

internal class DeviceAdminTool(
    val name: String,
    val description: String,
    val schema: ToolSchema = ToolSchema(),
    val readOnly: Boolean = true,
    val destructive: Boolean = false,
    val idempotent: Boolean = true,
    val available: DeviceAdminControls.() -> Boolean = { true },
    val run: DeviceAdminControls.(JsonObject) -> JsonObject,
)

internal val deviceAdminTools = listOf(
    DeviceAdminTool("get_device_admin_policies", "List Android's legacy admin policies and TFDroid's declarations and grants.") { policies() },
    DeviceAdminTool("get_device_security_status", "Read the keyguard, device lock and storage encryption status.") { security() },
    DeviceAdminTool("list_active_device_admins", "List the active admin components for the current Android user.") { activeAdmins() },
    DeviceAdminTool("get_device_lock_timeout", "Read the effective and TFDroid maximum inactivity timeouts in milliseconds. Zero means no policy.") { lockTimeout() },
    DeviceAdminTool("get_failed_unlock_attempts", "Read failed unlock attempts since the last successful unlock. Requires watch-login.",
        available = { hasPolicy(DeviceAdminInfo.USES_POLICY_WATCH_LOGIN) },
    ) { failedUnlockAttempts() },
    DeviceAdminTool("get_device_wipe_threshold", "Read the effective and TFDroid failed unlock thresholds for automatic data erasure. Zero disables the policy.") { wipeThreshold() },
    DeviceAdminTool(
        "lock_device_now", "Lock the device now. Requires force-lock.",
        readOnly = false, idempotent = false, available = { hasPolicy(DeviceAdminInfo.USES_POLICY_FORCE_LOCK) },
    ) { lockNow() },
    DeviceAdminTool(
        "set_device_lock_timeout", "Set TFDroid's maximum inactivity timeout in milliseconds. Zero clears it. Requires force-lock.",
        schema = argumentSchema("timeout_ms", "integer"), readOnly = false,
        available = { hasPolicy(DeviceAdminInfo.USES_POLICY_FORCE_LOCK) },
    ) { args -> setLockTimeout(args.nonnegativeInteger("timeout_ms", Long.MAX_VALUE)) },
    DeviceAdminTool(
        "set_device_wipe_threshold", "Erase the device or profile after this many failed unlock attempts. Zero clears TFDroid's policy. Requires watch-login and wipe-data.",
        schema = argumentSchema("attempts", "integer", Int.MAX_VALUE.toLong()), readOnly = false, destructive = true,
        available = { hasPolicy(DeviceAdminInfo.USES_POLICY_WATCH_LOGIN) && hasPolicy(DeviceAdminInfo.USES_POLICY_WIPE_DATA) },
    ) { args -> setWipeThreshold(args.nonnegativeInteger("attempts", Int.MAX_VALUE.toLong()).toInt()) },
    DeviceAdminTool(
        "deactivate_device_admin", "Request deactivation of TFDroid's legacy admin component.",
        readOnly = false, destructive = true, available = { canDeactivate() },
    ) { deactivate() },
    DeviceAdminTool(
        "wipe_device_data", "Permanently erase Android user or profile data. This can factory reset the device. Requires wipe-data and confirm=true.",
        schema = argumentSchema("confirm", "boolean"), readOnly = false, destructive = true, idempotent = false,
        available = { canWipe() },
    ) { args ->
        if (args.size != 1 || args["confirm"] != JsonPrimitive(true)) {
            throw DeviceAdminToolException("Provide confirm=true to erase data.", "invalid_arguments")
        }
        wipeData()
    },
)

private fun argumentSchema(name: String, type: String, maximum: Long? = null) = ToolSchema(
    properties = buildJsonObject {
        putJsonObject(name) {
            put("type", type)
            if (type == "integer") put("minimum", 0)
            maximum?.let { put("maximum", it) }
        }
    },
    required = listOf(name),
)

private fun JsonObject.nonnegativeInteger(name: String, maximum: Long): Long {
    val number = (get(name) as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull
    if (size == 1 && number != null && number in 0..maximum) return number
    throw DeviceAdminToolException("Provide $name as an integer from 0 through $maximum.", "invalid_arguments")
}
