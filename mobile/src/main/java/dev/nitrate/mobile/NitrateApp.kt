package dev.nitrate.mobile

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import okio.Path.Companion.toPath
import coil3.request.crossfade
import dev.nitrate.android.AppContainer
import kotlinx.coroutines.launch

class NitrateApp : Application(), SingletonImageLoader.Factory, AppContainer.Owner {
    override lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        dev.nitrate.android.CrashNote.install(this, BuildConfig.VERSION_NAME)
        container = AppContainer(this, clientName = dev.nitrate.core.remote.ClientNames.PHONE, version = BuildConfig.VERSION_NAME)
        // Music keeps playing out of the app, with a media notification and lock-screen controls.
        (container.listening as? dev.nitrate.android.playback.AndroidListening)?.onPlayer = { player ->
            dev.nitrate.mobile.platform.BackgroundPlayback.start(this, player)
        }
        // Keep the new-episode check scheduled to match its setting.
        kotlinx.coroutines.MainScope().launch { container.newEpisodes.ensureScheduled() }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .crossfade(true)
            // Keep artwork across launches and screens: a quarter of the app's memory for decoded
            // pictures, and up to 512 MB on disk (Jellyfin's tagged image URLs never go stale).
            .memoryCache { coil3.memory.MemoryCache.Builder().maxSizePercent(context, 0.25).build() }
            .diskCache {
                coil3.disk.DiskCache.Builder()
                    .directory(context.cacheDir.resolve("artwork").absolutePath.toPath())
                    .maxSizeBytes(512L * 1024 * 1024)
                    .build()
            }
            .build()
}
