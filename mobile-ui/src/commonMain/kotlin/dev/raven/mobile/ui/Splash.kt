package dev.raven.mobile.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.placeholders_loading
import dev.raven.mobile.ui.res.splash_logo
import dev.raven.mobile.ui.res.splash_name
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** SPLASH_RED in tools/generate-icons.py; also Android's `splash_red` and iOS's LaunchRed. */
private val SplashRed = Color(0xFF6E1214)
private val SplashPale = Color(0xFFF0E4D6)

/**
 * While the account is brought back: the logo and name just where the system put them opening the app
 * (Android's `Theme.Raven.Opening`, iOS's launch screen), so nothing moves as the app takes over.
 */
@Composable
fun Splash() {
    val label = stringResource(Res.string.placeholders_loading)
    // Only a slow server is waited for long enough to need saying.
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(1_500); slow = true }
    Box(Modifier.fillMaxSize().background(SplashRed).semantics { contentDescription = label }) {
        Image(painterResource(Res.drawable.splash_logo), null, Modifier.align(Alignment.Center).requiredSize(288.dp))
        Image(painterResource(Res.drawable.splash_name), null, Modifier.align(Alignment.BottomCenter).padding(bottom = 60.dp).size(200.dp, 80.dp))
        if (slow) CircularProgressIndicator(Modifier.align(Alignment.BottomCenter).padding(bottom = 26.dp).size(20.dp), color = SplashPale, strokeWidth = 2.dp)
    }
}
