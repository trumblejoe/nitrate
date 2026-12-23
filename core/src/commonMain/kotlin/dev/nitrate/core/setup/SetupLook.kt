package dev.nitrate.core.setup

import dev.nitrate.core.pages.AppStyle
import dev.nitrate.core.pages.DisplayPrefs
import dev.nitrate.core.pages.StyleChange
import dev.nitrate.core.pages.Styles
import dev.nitrate.core.pages.shortList

/** The setup's look step ([SetupStep.LOOK]): a few styles that differ most, the rest under More. */
object SetupLook {
    /** Today's look, the calm frame, the cinema and the gentle one. */
    val RECOMMENDED = listOf(AppStyle.GLASS, AppStyle.STEADY, AppStyle.MARQUEE, AppStyle.SOFT)

    /**
     * The style in use: the one picked, or Glass while nothing it sets was ever changed (Glass is the
     * defaults); null for a look of the user's own.
     */
    fun current(prefs: DisplayPrefs, tv: Boolean): AppStyle? = prefs.style ?: AppStyle.GLASS.takeIf { glass ->
        Styles.state(prefs.copy(style = glass), tv).changes.none { it is StyleChange.Setting || it is StyleChange.Page }
    }

    /** The styles shown first: the recommended ones and the one in use. */
    fun styles(prefs: DisplayPrefs, tv: Boolean): List<AppStyle> = shortList(AppStyle.entries, RECOMMENDED, current(prefs, tv), everything = false)

    /**
     * Whether to ask: when the setup is run [again] on purpose, else only while the user has no look yet (looks
     * follow the account, so one chosen on another device, or built by hand, is already here).
     */
    fun shouldAsk(prefs: DisplayPrefs, tv: Boolean, again: Boolean = false): Boolean =
        again || (prefs.style == null && !prefs.easyMode && current(prefs, tv) != null)
}
