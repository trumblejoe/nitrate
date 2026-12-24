package dev.nitrate.mobile

import dev.nitrate.android.checks.CheckDoor

/** The phone app's door for the device checks. */
class DeviceCheckDoor : CheckDoor(BuildConfig.VERSION_NAME) {
    override val container get() = (context!!.applicationContext as NitrateApp).container
}
