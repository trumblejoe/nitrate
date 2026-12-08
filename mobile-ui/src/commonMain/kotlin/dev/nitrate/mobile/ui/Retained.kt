package dev.nitrate.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel

/** Holds a screen's loaded data for as long as the screen is in the back stack. */
class RetainedValues : ViewModel() {
    val values = mutableMapOf<String, MutableState<Any?>>()
}

/**
 * Like `remember { mutableStateOf(initial()) }`, but kept while the screen is in the back stack,
 * so coming back to it (Back from a title) shows what it had instead of loading from scratch.
 */
@Suppress("UNCHECKED_CAST")
@Composable
fun <T> retained(key: String, initial: () -> T): MutableState<T> {
    // Built by the lambda, not by reflection: only Android can make a ViewModel from its class alone
    // (the desktop and iOS throw "Factory.create(String, CreationExtras) is not implemented").
    val holder: RetainedValues = viewModel(key = "retained-values") { RetainedValues() }
    return remember(key) { holder.values.getOrPut(key) { mutableStateOf(initial()) } } as MutableState<T>
}
