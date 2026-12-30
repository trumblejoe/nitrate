package dev.raven.android

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import dev.raven.core.jellyfin.ClientIdentity

/**
 * For a device whose Android gives no id: one made here at random and kept. Never worked out from the
 * model or firmware, which two devices of the same model share.
 */
internal fun ownId(context: Context): String {
    val kept = context.getSharedPreferences("identity", Context.MODE_PRIVATE)
    return kept.getString("device_id", null) ?: "raven-${java.util.UUID.randomUUID()}".also { kept.edit().putString("device_id", it).commit() }
}

/**
 * The device as the server sees it. Matches what the Jellyfin Kotlin SDK sent before Raven
 * dropped it (ANDROID_ID, user-set device name), so existing sign-ins stay tied to this device.
 */
@SuppressLint("HardwareIds")
internal fun androidIdentity(context: Context, clientName: String, version: String): ClientIdentity {
    val resolver = context.contentResolver
    val id = Settings.Secure.getString(resolver, Settings.Secure.ANDROID_ID)?.takeIf { it.isNotBlank() } ?: ownId(context)
    val userName = if (Build.VERSION.SDK_INT >= 25) Settings.Global.getString(resolver, Settings.Global.DEVICE_NAME) else null
    val name = userName?.takeIf { it.isNotBlank() }
        ?: if (Build.MODEL.startsWith(Build.MANUFACTURER, ignoreCase = true)) Build.MODEL else "${Build.MANUFACTURER} ${Build.MODEL}"
    return ClientIdentity(clientName = clientName, version = version, deviceId = id, deviceName = name)
}
