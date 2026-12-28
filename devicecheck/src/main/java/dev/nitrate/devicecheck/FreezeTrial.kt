package dev.nitrate.devicecheck

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Temporary: opens and leaves the player over and over, to see which decoder the emulator dies with. */
@RunWith(AndroidJUnit4::class)
class FreezeTrial {
    @Test fun rounds() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val args = InstrumentationRegistry.getArguments()
        fun arg(name: String) = args.getString(name)!!
        val app = arg("app")
        val touch = Touch(app, instrumentation, File(instrumentation.context.filesDir, "run").apply { mkdirs() })
        val door = Door(app, touch::shell)
        touch.shell("pm grant $app android.permission.POST_NOTIFICATIONS")
        touch.shell("settings put secure immersive_mode_confirmations confirmed")
        touch.open()
        PhoneWays(touch).home(arg("server"), arg("user"), arg("password"))
        val id = door.ask("titles").getJSONObject("start").getString("id")
        val player = PhonePlayer(touch, door)
        repeat(30) { n ->
            runCatching { player.starts(id) }.onFailure { Log.i("FreezeTrial", "round $n: ${it.message}") }
            Thread.sleep(3_000)
            player.close()
            touch.waitFor(10_000) { touch.width < touch.height }
            Log.i("FreezeTrial", "round $n done")
        }
    }
}
