package dev.raven.tv

import android.app.SearchManager
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import dev.raven.tv.channels.TvLinks
import dev.raven.tv.ui.RavenNavHost
import dev.raven.tv.ui.TvRequest
import dev.raven.tv.ui.theme.RavenTheme

class MainActivity : ComponentActivity() {
    private val requests get() = (application as RavenApp).requests

    // Theme music never plays while Raven is out of view.
    override fun onStart() {
        super.onStart()
        dev.raven.tv.ui.ambient.TvIdle.shown()
        (application as RavenApp).container.themeMusic.onAppShown()
        (application as RavenApp).container.onAppShown()
    }

    override fun onStop() {
        dev.raven.tv.ui.ambient.TvIdle.hidden()
        (application as RavenApp).container.themeMusic.onAppHidden()
        // A film's refresh rate kept for the menus ends with Raven: the TV's usual rate when it's back.
        dev.raven.tv.ui.player.resetRefreshRate(this)
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // The opening picture was the system's to show; the app's own window doesn't keep it behind every page.
        setTheme(R.style.Theme_Raven)
        super.onCreate(savedInstanceState)
        val container = (application as RavenApp).container
        if (savedInstanceState == null) take(intent)
        setContent {
            RavenTheme {
                // Screens deep in a page (the Customize panel) save settings through the container.
                androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.pages.LocalTvContainer provides container) {
                    RavenNavHost(container, requests)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    /** Every press counts as the TV being used (the ambient screensaver waits for none). */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        dev.raven.tv.ui.ambient.TvIdle.press()
        if (dev.raven.tv.ui.HoldBack.take(event)) return true
        return super.dispatchKeyEvent(event)
    }

    /** The remote's search (mic) button opens search, listening. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_SEARCH) {
            requests.value = TvRequest.Search("", voice = true)
            return true
        }
        if (event != null && dev.raven.tv.ui.home.UnfocusedMenuKey.take(event)) return true
        // Media keys nothing on screen used (no video open): they work the music, from any page.
        val listening = (application as RavenApp).container.listening
        if (listening != null && listening.state.value.active) when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> { listening.toggle(); return true }
            KeyEvent.KEYCODE_MEDIA_NEXT -> { listening.next(); return true }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { listening.previous(); return true }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean =
        (event != null && dev.raven.tv.ui.home.UnfocusedMenuKey.take(event)) || super.onKeyUp(keyCode, event)

    private fun take(intent: Intent?) {
        intent ?: return
        val request = when {
            intent.action == Intent.ACTION_SEARCH -> TvRequest.Search(intent.getStringExtra(SearchManager.QUERY).orEmpty(), voice = false)
            else -> TvLinks.parse(intent)?.let { (action, id) ->
                when {
                    action == "item" && id != null -> TvRequest.Open(id)
                    action == "play" && id != null -> TvRequest.Play(id)
                    else -> null
                }
            }
        }
        if (request != null) requests.value = request
    }
}
