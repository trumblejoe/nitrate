package dev.raven.mobile

import dev.raven.android.checks.CheckDoor

/** The phone app's door for the device checks. */
class DeviceCheckDoor : CheckDoor(BuildConfig.VERSION_NAME) {
    override val container get() = (context!!.applicationContext as RavenApp).container
}
