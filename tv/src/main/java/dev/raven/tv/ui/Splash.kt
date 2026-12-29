package dev.raven.tv.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import dev.raven.tv.R

/** While the account is brought back: the banner, as the system showed it opening the app (`Theme.Raven.Opening`). */
@Composable
fun Splash() {
    Image(painterResource(R.drawable.splash), stringResource(R.string.placeholders_loading), Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
}
