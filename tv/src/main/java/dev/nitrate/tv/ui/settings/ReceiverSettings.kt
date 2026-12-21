package dev.nitrate.tv.ui.settings

import dev.nitrate.core.words.isBlank
import dev.nitrate.android.words.said
import dev.nitrate.android.words.text
import dev.nitrate.android.words.string
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.core.playback.Equipment
import dev.nitrate.core.playback.PlaybackSettings
import dev.nitrate.core.receiver.DeviceKind
import dev.nitrate.core.receiver.NetworkDevice
import dev.nitrate.core.receiver.ReceiverLink
import dev.nitrate.core.receiver.ReceiverReader
import dev.nitrate.core.receiver.ReceiverSignal
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

/**
 * Picture & Sound → Receiver on the network: a Denon, Marantz, Yamaha, Onkyo, Pioneer or Integra
 * receiver to ask what it's playing (the TV & receiver check then reads it instead of asking).
 * What it says now shows under the line while the page is open.
 */
@Composable
internal fun ReceiverRow(settings: PlaybackSettings, update: ((PlaybackSettings) -> PlaybackSettings) -> Unit, reader: ReceiverReader, output: dev.nitrate.core.playback.SoundOutput? = null) {
    var open by remember { mutableStateOf(false) }
    val link = settings.receiver
    val now by produceState<ReceiverSignal?>(null, link) {
        value = null
        if (link == null) return@produceState
        while (true) {
            value = reader.signal(link)
            delay(3_000)
        }
    }
    ListItem(
        selected = false,
        onClick = { open = true },
        headlineContent = { Text(stringResource(R.string.receiver_settings_network_receiver)) },
        supportingContent = link?.let { { Text(now?.let { stringResource(R.string.receiver_settings_now, it.label) } ?: stringResource(R.string.receiver_settings_not_responding)) } },
        trailingContent = { Text("${link?.let { it.name.ifBlank { it.brand.label } } ?: stringResource(R.string.receiver_settings_none)}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
    )
    if (open) dev.nitrate.tv.ui.lists.TvDialog(onDismiss = { open = false }, width = 640) {
        var looked by remember { mutableStateOf(0) }
        val found by produceState<List<ReceiverLink>?>(null, looked) {
            value = null
            value = reader.find()
        }
        val first = remember { FocusRequester() }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.receiver_settings_network_receiver), style = MaterialTheme.typography.headlineSmall)
            OutlinedButton(onClick = { looked++ }, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.receiver_settings_search_again)) }
            val list = found
            when {
                list == null -> Text(stringResource(R.string.receiver_settings_searching), color = MaterialTheme.colorScheme.onSurfaceVariant)
                list.isEmpty() -> Text(stringResource(R.string.receiver_settings_none_found), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            list.orEmpty().forEach { r ->
                ListItem(
                    selected = r.host == link?.host,
                    onClick = {
                        update { s ->
                            val key = output?.key
                            val linked = s.copy(receiver = r)
                            if (key != null && r.model.isNotBlank() && key !in s.receiverModels) Equipment.withReceiverModel(linked, key, r.model) else linked
                        }
                        open = false
                    },
                    headlineContent = { Text(r.name.ifBlank { r.brand.label }) },
                    supportingContent = { Text("${r.brand.label} · ${r.host}") },
                )
            }
            if (link != null) ListItem(
                selected = false,
                onClick = { update { it.copy(receiver = null) }; open = false },
                headlineContent = { Text(stringResource(R.string.receiver_settings_none)) },
            )
        }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    }
}

/**
 * Picture & Sound → Receiver brand and Receiver model: the receiver or soundbar on this sound
 * output ([Equipment]). The brand is found where the HDMI name or the network says, else chosen; the
 * model is optional, typed or found on the network. Kept per output.
 */
@Composable
internal fun ReceiverModelRow(
    settings: PlaybackSettings,
    output: dev.nitrate.core.playback.SoundOutput,
    update: ((PlaybackSettings) -> PlaybackSettings) -> Unit,
    found: suspend () -> List<NetworkDevice> = { emptyList() },
) {
    val receivers: suspend () -> List<NetworkDevice> = { found().filter { it.kind != DeviceKind.TV } }
    Column {
        BrandRow(
            stringResource(R.string.receiver_settings_receiver_brand), output.label.text(), Equipment.RECEIVERS,
            settings.receiverBrands[output.key], Equipment.foundReceiver(settings, output), receivers,
            onDevice = { d -> update { Equipment.withReceiver(it, output.key, d) } },
        ) { brand -> update { Equipment.withReceiverBrand(it, output.key, brand) } }
        ModelRow(
            stringResource(R.string.receiver_settings_receiver_model), output.label.text(), settings.receiverModels[output.key], receivers,
            onDevice = { d -> update { Equipment.withReceiver(it, output.key, d) } },
        ) { model -> update { Equipment.withReceiverModel(it, output.key, model) } }
    }
}

/** Picture & Sound → TV brand and TV model: the TV this device shows on ([Equipment]); the wiring guide names its brand's menus. */
@Composable
internal fun TvModelRow(
    settings: PlaybackSettings,
    hdmiName: String,
    update: ((PlaybackSettings) -> PlaybackSettings) -> Unit,
    found: suspend () -> List<NetworkDevice> = { emptyList() },
) {
    val tvs: suspend () -> List<NetworkDevice> = { found().filter { it.kind == DeviceKind.TV } }
    Column {
        BrandRow(
            stringResource(R.string.receiver_settings_tv_brand), null, Equipment.TVS,
            settings.tvBrand.ifBlank { null }, Equipment.foundTv(settings, hdmiName), tvs,
            onDevice = { d -> update { Equipment.withTv(it, d) } },
        ) { brand -> update { Equipment.withTvBrand(it, brand) } }
        ModelRow(
            stringResource(R.string.receiver_settings_tv_model), null, settings.tvModel.ifBlank { null }, tvs,
            onDevice = { d -> update { Equipment.withTv(it, d) } },
        ) { model -> update { Equipment.withTvModel(it, model) } }
    }
}

/** A brand's name on screen: as stored, "Other" in words. */
@Composable
private fun brandName(brand: String): String = if (brand == Equipment.OTHER) stringResource(R.string.receiver_settings_brand_other) else brand

/**
 * A brand's line and its choices: Automatic (what was found named), the devices on the home network
 * (each fills in its brand and model), then the brands and Other. [onChoose] gets null for Automatic.
 */
@Composable
private fun BrandRow(
    title: String,
    subtitle: String?,
    brands: List<String>,
    chosen: String?,
    detected: String?,
    found: suspend () -> List<NetworkDevice>,
    onDevice: (NetworkDevice) -> Unit,
    onChoose: (String?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    ListItem(
        selected = false,
        onClick = { open = true },
        headlineContent = { Text(title) },
        supportingContent = if (chosen == null && detected != null) { { Text(stringResource(R.string.receiver_settings_brand_found)) } } else subtitle?.let { { Text(it) } },
        trailingContent = { Text("${(chosen ?: detected)?.let { brandName(it) } ?: stringResource(R.string.receiver_settings_not_set)}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
    )
    if (open) dev.nitrate.tv.ui.lists.TvDialog(onDismiss = { open = false }, width = 640) {
        val nearby by produceState<List<NetworkDevice>?>(null) { value = found() }
        val first = remember { FocusRequester() }
        fun choose(brand: String?) {
            onChoose(brand)
            open = false
        }
        val all = brands + Equipment.OTHER
        Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            subtitle?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            ListItem(
                selected = chosen == null,
                onClick = { choose(null) },
                headlineContent = { Text(detected?.let { stringResource(R.string.receiver_settings_brand_automatic_found, it) } ?: stringResource(R.string.receiver_settings_brand_automatic)) },
                modifier = if (chosen !in all) Modifier.focusRequester(first) else Modifier,
            )
            NearbyDevices(nearby) { onDevice(it); open = false }
            all.forEach { b ->
                ListItem(
                    selected = b == chosen,
                    onClick = { choose(b) },
                    headlineContent = { Text(brandName(b)) },
                    modifier = if (b == chosen) Modifier.focusRequester(first) else Modifier,
                )
            }
        }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    }
}

/** A model's line: typed (the remote's keyboard, or the phone's Type), taken from a device on the home network, or None. */
@Composable
private fun ModelRow(
    title: String,
    subtitle: String?,
    chosen: String?,
    found: suspend () -> List<NetworkDevice>,
    onDevice: (NetworkDevice) -> Unit,
    onChoose: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    ListItem(
        selected = false,
        onClick = { open = true },
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { { Text(it) } },
        trailingContent = { Text("${chosen ?: stringResource(R.string.receiver_settings_not_set)}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
    )
    if (open) dev.nitrate.tv.ui.lists.TvDialog(onDismiss = { open = false }, width = 640) {
        val nearby by produceState<List<NetworkDevice>?>(null) { value = found() }
        var query by remember { mutableStateOf("") }
        val first = remember { FocusRequester() }
        fun choose(model: String) {
            onChoose(model)
            open = false
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            subtitle?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            dev.nitrate.tv.ui.components.TvTextField(query, { query = it }, stringResource(R.string.receiver_settings_enter_model), Modifier.fillMaxWidth().focusRequester(first))
            val typed = Equipment.tidy(query)
            if (typed.isNotEmpty()) ListItem(selected = false, onClick = { choose(typed) }, headlineContent = { Text(stringResource(R.string.receiver_settings_use_typed, typed)) })
            else NearbyDevices(nearby) { onDevice(it); open = false }
            if (chosen != null) ListItem(selected = false, onClick = { choose("") }, headlineContent = { Text(stringResource(R.string.receiver_settings_none)) })
        }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    }
}

/** What's announced on the home network, with its full model number; null: still searching. */
@Composable
private fun NearbyDevices(nearby: List<NetworkDevice>?, onChoose: (NetworkDevice) -> Unit) {
    if (nearby == null) Text(stringResource(R.string.receiver_settings_searching_network), color = MaterialTheme.colorScheme.onSurfaceVariant)
    nearby.orEmpty().forEach { d ->
        ListItem(
            selected = false,
            onClick = { onChoose(d) },
            headlineContent = { Text(d.label) },
            supportingContent = { Text(stringResource(R.string.receiver_settings_on_network, d.name)) },
        )
    }
}

/**
 * The three ways a box can be wired, to choose from: the one found here marked, each with what it
 * means in a few words. [onChoose] gets the wiring picked; [first] goes on the found one (else the first).
 */
@Composable
internal fun WiringChoices(found: dev.nitrate.core.playback.WiringFound?, chosen: dev.nitrate.core.playback.Wiring?, first: FocusRequester, onChoose: (dev.nitrate.core.playback.Wiring) -> Unit) {
    val focused = chosen ?: found?.wiring ?: dev.nitrate.core.playback.Wiring.entries.first()
    dev.nitrate.core.playback.Wiring.entries.forEach { w ->
        ListItem(
            selected = w == (chosen ?: found?.wiring),
            onClick = { onChoose(w) },
            headlineContent = { Text(w.label.text(), style = MaterialTheme.typography.titleLarge) },
            supportingContent = {
                Text(
                    listOfNotNull(
                        wiringDetail(w),
                        found?.takeIf { it.wiring == w }?.let { listOfNotNull(stringResource(R.string.receiver_settings_found, it.source.label.text()), it.why.takeIf { y -> !y.isBlank }?.text()).joinToString(" · ") },
                    ).joinToString(" · "),
                )
            },
            modifier = if (w == focused) Modifier.focusRequester(first) else Modifier,
        )
    }
}

/** What a wiring means for sound and picture, in a few words. */
@Composable
internal fun wiringDetail(w: dev.nitrate.core.playback.Wiring): String = when (w) {
    dev.nitrate.core.playback.Wiring.TV -> stringResource(R.string.receiver_settings_wiring_tv)
    dev.nitrate.core.playback.Wiring.TV_THEN_RECEIVER -> stringResource(R.string.receiver_settings_wiring_arc)
    dev.nitrate.core.playback.Wiring.RECEIVER_THEN_TV -> stringResource(R.string.receiver_settings_wiring_through)
}

/**
 * Picture & Sound → Connected: how the box is wired ([dev.nitrate.core.playback.WiringDetect]),
 * found from the receiver, the HDMI report or the HDMI device's name, or chosen. Choosing the one
 * found goes back to following what's found.
 */
/** "How to set it up": the steps for the wiring in use ([dev.nitrate.core.playback.WiringGuide]), named for the receiver's and TV's makers where they're known. */
@Composable
internal fun WiringGuideRow(settings: PlaybackSettings, outputName: String?) {
    val wiring = settings.wiringNow ?: return
    var open by remember { mutableStateOf(false) }
    ListItem(
        selected = false,
        onClick = { open = true },
        headlineContent = { Text(stringResource(R.string.receiver_settings_guide)) },
        supportingContent = { Text(stringResource(R.string.receiver_settings_guide_detail)) },
        trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
    )
    if (open) WiringGuideDialog(settings, outputName) { open = false }
}

/** The steps for the wiring in use, with the live line on top: opened from "How to set it up" and from Your setup. */
@Composable
internal fun WiringGuideDialog(settings: PlaybackSettings, outputName: String?, onDismiss: () -> Unit) {
    val wiring = settings.wiringNow ?: dev.nitrate.core.playback.WiringFound(dev.nitrate.core.playback.Wiring.RECEIVER_THEN_TV, dev.nitrate.core.playback.WiringSource.CHOSEN)
    dev.nitrate.tv.ui.lists.TvDialog(onDismiss = onDismiss, width = 820) {
        val guide = dev.nitrate.core.playback.WiringGuide
        val hdr = rememberDisplayHdr()
        // Asked as it was on opening: the step stays put (and keeps focus) while the line on top changes.
        val missing = remember { guide.missing(hdr) }
        val steps = guide.steps(
            wiring.wiring,
            receiver = guide.receiverMaker(Equipment.receiverBrand(settings, outputName)),
            tv = guide.tvMaker(Equipment.tvBrand(settings, outputName)),
            earc = wiring.earc,
            missing = missing,
        )
        val first = remember { FocusRequester() }
        Text(wiring.label.text(), style = MaterialTheme.typography.headlineSmall)
        // Live: what the screen says it takes, read again as the HDMI chain changes, so each step is seen to work.
        val (reaches, said) = guide.now(hdr)
        Text(
            if (reaches == false) stringResource(R.string.receiver_settings_warning, said.text()) else said.text(),
            style = MaterialTheme.typography.titleMedium,
            color = when (reaches) { true -> androidx.compose.ui.graphics.Color(0xFF81C784); false -> androidx.compose.ui.graphics.Color(0xFFFFB74D); null -> MaterialTheme.colorScheme.onSurfaceVariant },
        )
        // A handful of steps: a plain column, scrolled as focus moves down it.
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()),
        ) {
            steps.forEachIndexed { n, step ->
                // Each step takes focus, so ▲▼ reads down the list.
                ListItem(
                    selected = false,
                    onClick = {},
                    leadingContent = { Text("${n + 1}", style = MaterialTheme.typography.titleMedium) },
                    headlineContent = { Text(step.title.text()) },
                    supportingContent = { Text(step.detail.text()) },
                    modifier = if (n == 0) Modifier.focusRequester(first) else Modifier,
                )
            }
        }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    }
}

@Composable
internal fun WiringRow(settings: PlaybackSettings, update: ((PlaybackSettings) -> PlaybackSettings) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    val now = settings.wiringNow
    ListItem(
        selected = false,
        onClick = { open = true },
        modifier = modifier,
        headlineContent = { Text(stringResource(R.string.receiver_settings_connected)) },
        supportingContent = now?.let { n -> { Text(n.source.label.text() + (n.why.takeIf { !it.isBlank && n.source != dev.nitrate.core.playback.WiringSource.CHOSEN }?.let { " · " + it.text() } ?: "")) } },
        trailingContent = { Text("${now?.label?.text() ?: stringResource(R.string.receiver_settings_not_set)}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
    )
    if (open) dev.nitrate.tv.ui.lists.TvDialog(onDismiss = { open = false }, width = 720) {
        val first = remember { FocusRequester() }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.receiver_settings_how_connected), style = MaterialTheme.typography.headlineSmall)
            WiringChoices(settings.wiringFound, settings.wiring, first) { w ->
                // The one found: follow what's found from now on; another: kept as chosen.
                update { it.copy(wiring = w.takeIf { c -> c != it.wiringFound?.wiring }) }
                open = false
            }
        }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    }
}

/**
 * The HDR kinds the screen says it takes ([dev.nitrate.android.playback.DisplayInfo]), read again
 * whenever Android says the display changed (a cable, an input, the receiver's setting) and every
 * few seconds besides, as some boxes only notice on the next read.
 */
@Composable
internal fun rememberDisplayHdr(): Set<String>? {
    val context = androidx.compose.ui.platform.LocalContext.current
    val hdr by produceState<Set<String>?>(dev.nitrate.android.playback.DisplayInfo.read(context)?.hdr) {
        val manager = context.getSystemService(android.hardware.display.DisplayManager::class.java)
        val listener = object : android.hardware.display.DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) {}
            override fun onDisplayRemoved(displayId: Int) {}
            override fun onDisplayChanged(displayId: Int) { value = dev.nitrate.android.playback.DisplayInfo.read(context)?.hdr }
        }
        manager?.registerDisplayListener(listener, android.os.Handler(android.os.Looper.getMainLooper()))
        try {
            while (true) {
                delay(3_000)
                value = dev.nitrate.android.playback.DisplayInfo.read(context)?.hdr
            }
        } finally {
            manager?.unregisterDisplayListener(listener)
        }
    }
    return hdr
}

/** What Android says of the screen: the mode now, the largest mode it lists, and its HDR kinds. */
internal fun readDisplaySeen(context: android.content.Context): dev.nitrate.core.playback.DisplaySeen? = runCatching {
    val info = dev.nitrate.android.playback.DisplayInfo.read(context) ?: return null
    val display = context.getSystemService(android.hardware.display.DisplayManager::class.java)?.getDisplay(android.view.Display.DEFAULT_DISPLAY)
    val biggest = display?.supportedModes?.maxWithOrNull(compareBy<android.view.Display.Mode>({ it.physicalWidth * it.physicalHeight }, { it.refreshRate }))
    dev.nitrate.core.playback.DisplaySeen(
        info.width, info.height, info.hz,
        biggest?.physicalWidth ?: info.width, biggest?.physicalHeight ?: info.height, biggest?.refreshRate ?: info.hz,
        info.hdr,
        display?.supportedModes.orEmpty().map { "${it.physicalWidth}×${it.physicalHeight} at ${"%.2f".format(it.refreshRate)} Hz" }.distinct(),
        filmRate = display?.supportedModes?.takeIf { it.isNotEmpty() }?.any { it.refreshRate in 23.9f..24.1f },
    )
}.getOrNull()

/**
 * "What the TV tells the box": the screen's sheet in plain lines (who's at the other end, picture,
 * HDR, sound; [dev.nitrate.core.playback.ScreenSheet]), read again every few seconds, with Keep this
 * reading to compare one setup with another (through the receiver, straight into the TV) line by line.
 */
@Composable
internal fun ScreenSheetRow(
    hdmiReport: () -> dev.nitrate.core.playback.EdidFacts?,
    settings: PlaybackSettings,
    update: ((PlaybackSettings) -> PlaybackSettings) -> Unit,
    /** Sends a log to the server (Dashboard → Logs) and answers the file's name; null: not offered. */
    sendLog: (suspend (String) -> String)? = null,
) {
    var open by remember { mutableStateOf(false) }
    ListItem(
        selected = false,
        onClick = { open = true },
        headlineContent = { Text(stringResource(R.string.receiver_settings_sheet)) },
        supportingContent = { Text(settings.sheetKept?.let { stringResource(R.string.receiver_settings_sheet_kept, it.label) } ?: stringResource(R.string.receiver_settings_sheet_detail)) },
        trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
    )
    if (!open) return
    val context = androidx.compose.ui.platform.LocalContext.current
    val output by dev.nitrate.android.playback.SoundOutputs.current(context).collectAsState()
    val label = settings.wiringNow?.wiring?.label?.text() ?: stringResource(R.string.receiver_settings_this_setup)
    // Read again every few seconds: a cable, an input or a setting changed shows here without leaving.
    val sheet by produceState<dev.nitrate.core.playback.ScreenSheet?>(null, output) {
        while (true) {
            val report = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { hdmiReport() }.getOrNull() }
            value = dev.nitrate.core.playback.ScreenSheet.of(label, System.currentTimeMillis(), readDisplaySeen(context), report, output, android.os.Build.MODEL)
            delay(3_000)
        }
    }
    dev.nitrate.tv.ui.lists.TvDialog(onDismiss = { open = false }, width = 1000) {
        val first = remember { FocusRequester() }
        val kept = settings.sheetKept
        Text(stringResource(R.string.receiver_settings_sheet), style = MaterialTheme.typography.headlineSmall)
        Text(
            kept?.let { stringResource(R.string.receiver_settings_beside_kept, it.label) } ?: stringResource(R.string.receiver_settings_read_live),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            dev.nitrate.tv.ui.theme.Button(
                onClick = { sheet?.let { s -> update { it.copy(sheetKept = s.copy(label = label)) } } },
                modifier = Modifier.focusRequester(first),
            ) { Text(if (kept == null) stringResource(R.string.receiver_settings_keep_reading) else stringResource(R.string.receiver_settings_keep_instead)) }
            if (kept != null) OutlinedButton(onClick = { update { it.copy(sheetKept = null) } }) { Text(stringResource(R.string.receiver_settings_forget_kept)) }
            if (sendLog != null) {
                val scope = androidx.compose.runtime.rememberCoroutineScope()
                var sent by remember { mutableStateOf<String?>(null) }
                OutlinedButton(onClick = {
                    val s = sheet ?: return@OutlinedButton
                    sent = context.getString(R.string.receiver_settings_sending)
                    scope.launch {
                        sent = runCatching { sendLog(s.log(kept, dev.nitrate.tv.BuildConfig.VERSION_NAME, android.os.Build.MODEL) { it.string() }) }
                            .fold({ context.getString(R.string.receiver_settings_sent, it) }, { context.getString(R.string.receiver_settings_not_sent, it.said() ?: context.getString(R.string.receiver_settings_not_accepted)) })
                    }
                }) { Text(sent ?: stringResource(R.string.receiver_settings_send)) }
            }
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()),
        ) {
            val rows = sheet?.compare(kept).orEmpty()
            if (sheet == null) Text(stringResource(R.string.receiver_settings_reading), color = MaterialTheme.colorScheme.onSurfaceVariant)
            var group: dev.nitrate.core.words.Words? = null
            rows.forEach { r ->
                if (r.group != group) {
                    group = r.group
                    Text(r.group.text(), style = MaterialTheme.typography.titleMedium, modifier = androidx.compose.ui.Modifier.padding(top = 10.dp))
                }
                // Each line takes focus, so ▲▼ reads down the sheet.
                ListItem(
                    selected = false,
                    onClick = {},
                    headlineContent = { Text(r.name.text()) },
                    supportingContent = {
                        val now = r.now.text()
                        val old = r.kept?.text().orEmpty()
                        val missing = stringResource(R.string.receiver_settings_not_reported_lower)
                        Text(
                            if (kept == null) now.ifEmpty { stringResource(R.string.receiver_settings_not_reported) }
                            else stringResource(R.string.receiver_settings_compare_line, now.ifEmpty { missing }, kept.label, old.ifEmpty { missing }),
                        )
                    },
                    trailingContent = if (r.changed) { { Text(stringResource(R.string.receiver_settings_changed), color = androidx.compose.ui.graphics.Color(0xFFFFB74D)) } } else null,
                )
            }
        }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    }
}
