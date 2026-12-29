package dev.raven.tv

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import okio.Path.Companion.toPath
import coil3.request.transitionFactory
import dev.raven.android.AppContainer

class RavenApp : Application(), SingletonImageLoader.Factory, AppContainer.Owner {
    override lateinit var container: AppContainer
        private set

    /** Something the home screen, voice search, the remote or the device checks asked for; the UI takes it once signed in. */
    val requests = kotlinx.coroutines.flow.MutableStateFlow<dev.raven.tv.ui.TvRequest?>(null)

    override fun onCreate() {
        super.onCreate()
        dev.raven.android.CrashNote.install(this, BuildConfig.VERSION_NAME)
        container = AppContainer(this, clientName = dev.raven.core.remote.ClientNames.MAIN, version = BuildConfig.VERSION_NAME, fromStore = BuildConfig.FROM_STORE)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            // Fade in only what came over the network: a picture read from the disk cache shows at
            // once (fading those up from the card's grey flashed dark as rows slid in on a Fire TV Stick).
            .transitionFactory(NetworkCrossfade)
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

/** Coil's cross-fade for pictures that came over the network; none for ones from the memory or disk cache. */
private object NetworkCrossfade : coil3.transition.Transition.Factory {
    private val fade = coil3.transition.CrossfadeTransition.Factory()

    override fun create(target: coil3.transition.TransitionTarget, result: coil3.request.ImageResult): coil3.transition.Transition =
        if (result is coil3.request.SuccessResult && result.dataSource != coil3.decode.DataSource.NETWORK) coil3.transition.Transition.Factory.NONE.create(target, result)
        else fade.create(target, result)
}
