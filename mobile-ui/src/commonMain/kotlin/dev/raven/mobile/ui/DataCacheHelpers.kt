package dev.raven.mobile.ui

/** The running app's container, provided by [MobileApp] (null in previews and tests of single screens). */
val LocalAppContainer = androidx.compose.runtime.staticCompositionLocalOf<dev.raven.android.AppContainer?> { null }

/** The app's [dev.raven.android.storage.DataCache], when running in the app (not in previews or tests). */
@androidx.compose.runtime.Composable
fun rememberDataCache(): dev.raven.android.storage.DataCache? = LocalAppContainer.current?.dataCache

/**
 * The user's playlists and collections for an Add-to picker: last time's at once (from the cache),
 * then fresh ones from the server.
 */
@androidx.compose.runtime.Composable
fun rememberListChoices(server: dev.raven.core.MediaServer, canCollect: Boolean): androidx.compose.runtime.State<dev.raven.core.lists.ListChoices?> {
    val cache = rememberDataCache()
    return androidx.compose.runtime.produceState<dev.raven.core.lists.ListChoices?>(null, canCollect) {
        val account = server.currentAccountKey ?: "${server.serverUrl}|${server.userId}"
        val key = dev.raven.core.lists.AddToLists.cacheKey(canCollect)
        cache?.read(account, key, dev.raven.core.lists.ListChoices.serializer())?.let { value = it }
        val fresh = dev.raven.core.lists.AddToLists.load(server, canCollect)
        value = fresh
        cache?.write(account, key, fresh, dev.raven.core.lists.ListChoices.serializer())
    }
}
