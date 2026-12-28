package dev.nitrate.mobile.ui

import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.fillMaxHeight
import dev.nitrate.android.words.said
import dev.nitrate.android.words.text
import dev.nitrate.android.words.string
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material3.Switch
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.material.icons.filled.Close
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import dev.nitrate.core.plugins.PlaybackControls
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AssistChip
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Tab
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.produceState
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.nitrate.core.plugins.current
import dev.nitrate.core.plugins.settings
import dev.nitrate.core.writing.Element
import dev.nitrate.core.writing.ExportFormat
import dev.nitrate.core.writing.Fountain
import dev.nitrate.core.writing.ScriptPage
import dev.nitrate.core.writing.Scripts
import dev.nitrate.core.writing.WritingPlugin
import dev.nitrate.core.writing.WritingSettings
import dev.nitrate.core.plugins.update
import dev.nitrate.android.writing.RevisionPrint
import dev.nitrate.android.writing.SessionReadingLink
import dev.nitrate.android.writing.TableReader
import dev.nitrate.android.writing.compareWithFile
import dev.nitrate.android.writing.noteExported
import dev.nitrate.android.writing.updateFromFile
import dev.nitrate.mobile.ui.res.writing_screen_reading_offer
import dev.nitrate.mobile.ui.res.writing_screen_tab_table_read
import dev.nitrate.android.writing.ScriptExports
import dev.nitrate.core.writing.story.revision
import dev.nitrate.mobile.platform.rememberFilePickers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import dev.nitrate.mobile.ui.res.writing_screen_find
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.*
import dev.nitrate.mobile.ui.res.cancel
import dev.nitrate.mobile.ui.res.writing_screen_back
import dev.nitrate.mobile.ui.res.writing_screen_close_writing
import dev.nitrate.mobile.ui.res.writing_screen_comment
import dev.nitrate.mobile.ui.res.writing_screen_delete
import dev.nitrate.mobile.ui.res.writing_screen_delete_ellipsis
import dev.nitrate.mobile.ui.res.writing_screen_documents
import dev.nitrate.mobile.ui.res.writing_screen_done
import dev.nitrate.mobile.ui.res.writing_screen_element_action
import dev.nitrate.mobile.ui.res.writing_screen_element_character
import dev.nitrate.mobile.ui.res.writing_screen_element_dialogue
import dev.nitrate.mobile.ui.res.writing_screen_element_paren
import dev.nitrate.mobile.ui.res.writing_screen_element_scene
import dev.nitrate.mobile.ui.res.writing_screen_element_transition
import dev.nitrate.mobile.ui.res.writing_screen_failed
import dev.nitrate.mobile.ui.res.writing_screen_import_failed
import dev.nitrate.mobile.ui.res.writing_screen_keep_on_device
import dev.nitrate.mobile.ui.res.writing_screen_kept_on_device
import dev.nitrate.mobile.ui.res.writing_screen_me
import dev.nitrate.mobile.ui.res.writing_screen_more
import dev.nitrate.mobile.ui.res.writing_screen_move
import dev.nitrate.mobile.ui.res.writing_screen_move_failed
import dev.nitrate.mobile.ui.res.writing_screen_move_text
import dev.nitrate.mobile.ui.res.writing_screen_move_text_others
import dev.nitrate.mobile.ui.res.writing_screen_move_text_removed
import dev.nitrate.mobile.ui.res.writing_screen_move_text_removed_others
import dev.nitrate.mobile.ui.res.writing_screen_move_title
import dev.nitrate.mobile.ui.res.writing_screen_move_to_account
import dev.nitrate.mobile.ui.res.writing_screen_moved_to
import dev.nitrate.mobile.ui.res.writing_screen_new_script
import dev.nitrate.mobile.ui.res.writing_screen_off
import dev.nitrate.mobile.ui.res.writing_screen_place_when
import dev.nitrate.mobile.ui.res.writing_screen_open_failed
import dev.nitrate.mobile.ui.res.writing_screen_pin
import dev.nitrate.mobile.ui.res.writing_screen_restored
import dev.nitrate.mobile.ui.res.writing_screen_saved
import dev.nitrate.mobile.ui.res.writing_screen_saved_backed_up
import dev.nitrate.mobile.ui.res.writing_screen_saved_backup_waiting
import dev.nitrate.mobile.ui.res.writing_screen_script_actions
import dev.nitrate.mobile.ui.res.writing_screen_sending
import dev.nitrate.mobile.ui.res.writing_screen_share_with_people
import dev.nitrate.mobile.ui.res.writing_screen_shared_offline
import dev.nitrate.mobile.ui.res.writing_screen_sharing
import dev.nitrate.mobile.ui.res.writing_screen_someone
import dev.nitrate.mobile.ui.res.writing_screen_tab_activity
import dev.nitrate.mobile.ui.res.writing_screen_tab_drafts
import dev.nitrate.mobile.ui.res.writing_screen_tab_reports
import dev.nitrate.mobile.ui.res.writing_screen_tab_lists
import dev.nitrate.mobile.ui.res.writing_screen_tab_map
import dev.nitrate.mobile.ui.res.writing_screen_tab_scenes
import dev.nitrate.mobile.ui.res.writing_screen_tab_script
import dev.nitrate.mobile.ui.res.writing_screen_transfer_keep_open
import dev.nitrate.mobile.ui.res.writing_screen_transfer_no_address
import dev.nitrate.mobile.ui.res.writing_screen_transfer_off_background
import dev.nitrate.mobile.ui.res.writing_screen_transfer_open
import dev.nitrate.mobile.ui.res.writing_screen_transfer_page
import dev.nitrate.mobile.ui.res.writing_screen_unshared
import dev.nitrate.mobile.ui.res.writing_screen_who_wrote
import dev.nitrate.mobile.ui.res.writing_screen_with_others
import dev.nitrate.mobile.ui.res.writing_screen_words_pages
import dev.nitrate.mobile.ui.res.writing_screen_working_out_writers
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

private val ELEMENTS = listOf(
    Res.string.writing_screen_element_scene to Element.SCENE_HEADING,
    Res.string.writing_screen_element_action to Element.ACTION,
    Res.string.writing_screen_element_character to Element.CHARACTER,
    Res.string.writing_screen_element_paren to Element.PARENTHETICAL,
    Res.string.writing_screen_element_dialogue to Element.DIALOGUE,
    Res.string.writing_screen_element_transition to Element.TRANSITION,
)

/** Hardware-keyboard shortcuts, the same as on TV: Ctrl+1-6 set the line's element. */
private val ELEMENT_KEYS = mapOf(
    Key.One to Element.SCENE_HEADING,
    Key.Two to Element.ACTION,
    Key.Three to Element.CHARACTER,
    Key.Four to Element.PARENTHETICAL,
    Key.Five to Element.DIALOGUE,
    Key.Six to Element.TRANSITION,
)

/**
 * Fountain editor: element buttons for touch, Ctrl shortcuts for a keyboard, saves as you type.
 * As a [pane] beside the video it has a compact header and [playback] keys (Ctrl+K play/pause,
 * Ctrl+J back 10 s, Ctrl+L forward 30 s).
 */
@Composable
fun WritingScreen(
    actions: AppActions,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    pane: Boolean = false,
    playback: PlaybackControls? = null,
    /** Extra header buttons, e.g. the player's split choice when shown as a [pane]. */
    headerActions: @Composable () -> Unit = {},
    /** The player's small picture over this screen, whose place is left clear; null when it isn't there. */
    picture: dev.nitrate.core.playback.SmallPicture? = null,
) {
    val store = actions.container.writing
    val settings by actions.container.plugins.host.store.settings(WritingPlugin.id, WritingSettings()).collectAsState(WritingSettings())
    val docs by store.docs.collectAsState()
    val deleted by store.deleted.collectAsState()
    var docId by remember { mutableStateOf<String?>(null) }
    var value by remember { mutableStateOf(TextFieldValue("")) }
    var saved by remember { mutableStateOf("") }
    var showDocs by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var exports by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var showTransfer by remember { mutableStateOf(false) }
    // Signing the TV in to Fade In from here, where this phone and the server can.
    val fadeInSignIn = LocalAppContainer.current?.fadeInSignIn
    var tvSignIn by remember { mutableStateOf(false) }
    val tvSignInOffered by androidx.compose.runtime.produceState(false, fadeInSignIn) { this.value = fadeInSignIn?.available() == true }
    if (tvSignIn && fadeInSignIn != null) FadeInTvSignInDialog(fadeInSignIn::send) { tvSignIn = false }
    // Fade In Access in place of the script, and a file downloaded there. Null until it's known which of the two opens.
    var place by remember { mutableStateOf<WritingPlace?>(null) }
    val access = place == WritingPlace.FADE_IN
    val fadeInState = dev.nitrate.mobile.platform.rememberFadeInState(actions.server.currentAccountKey.orEmpty())
    var fromAccess by remember { mutableStateOf<ByteArray?>(null) }
    // Bringing Fade In's scripts into Nitrate; [accessNote] says how it went over Fade In's page.
    val copies = actions.container.fadeInCopies
    val bringing by (copies?.working ?: remember { kotlinx.coroutines.flow.MutableStateFlow(false) }).collectAsState()
    val pairs by store.pairs.collectAsState()
    val waiting by store.waiting.collectAsState()
    var accessNote by remember { mutableStateOf<dev.nitrate.core.words.Words?>(null) }
    var which by remember { mutableStateOf<dev.nitrate.android.writing.FadeInCopies.Outcome.Which?>(null) }
    val scope = rememberCoroutineScope()
    val platformActions = dev.nitrate.mobile.platform.rememberPlatformActions()
    var sharing by remember { mutableStateOf(false) }

    // A shared script (Companion plugin): everyone's changes merge as they type.
    val shared = actions.container.sharedWriting
    val sharedOn by shared.available.collectAsState(false)
    val linkedId = docs.firstOrNull { it.id == docId }?.sharedId
    val session = remember(docId, linkedId, sharedOn) { docId?.takeIf { linkedId != null && sharedOn }?.let { shared.session(it, scope) } }
    DisposableEffect(session) {
        session?.start()
        onDispose { session?.close() }
    }
    val others by (session?.others ?: kotlinx.coroutines.flow.MutableStateFlow(emptyList())).collectAsState()
    val sessionStatus by (session?.status ?: kotlinx.coroutines.flow.MutableStateFlow(null)).collectAsState()
    val sessionPending by (session?.pending ?: kotlinx.coroutines.flow.MutableStateFlow(false)).collectAsState()
    LaunchedEffect(session) {
        val s = session ?: return@LaunchedEffect
        if (value.text != s.text.value) {
            // Typed here since the last save (the server came back mid-line): the session takes it.
            if (value.text != saved) s.edit(value.text, value.selection.start)
            else value = TextFieldValue(s.text.value, TextRange(s.text.value.length))
        }
        // Others' changes: the text moves under the cursor, which keeps its place in the words.
        s.remote.collect { change ->
            val t = s.text.value
            val sel = value.selection
            value = TextFieldValue(t, TextRange(change.op.transformIndex(sel.start).coerceIn(0, t.length), change.op.transformIndex(sel.end).coerceIn(0, t.length)))
        }
    }
    LaunchedEffect(sessionStatus) {
        if (sessionStatus == dev.nitrate.core.writing.SharedScriptSession.Status.UNAVAILABLE) {
            docId?.let { shared.lost(it) }
            status = getString(Res.string.writing_screen_unshared)
        }
    }
    /**
     * Every change to the text goes through here, so a shared script hears of it. With typing
     * help, Enter alone leaves the blank lines a screenplay needs (core `ScriptAssist`).
     */
    // What the writer types counts towards the daily goal (not others' changes, moves or restores).
    val typedToday = remember { WrittenSoFar() }
    fun change(v: TextFieldValue, typed: Boolean = false) {
        val old = value
        val smart = if (settings.typingHelp && v.selection.collapsed) {
            dev.nitrate.core.writing.ScriptAssist.enterTyped(old.text, old.selection.start, !old.selection.collapsed, v.text, v.selection.start)
        } else null
        val next = smart?.let { TextFieldValue(it.text, TextRange(it.caret)) } ?: v
        if (typed && next.text != old.text) typedToday.add(dev.nitrate.core.writing.WritingGoals.measure(old.text, next.text))
        value = next
        session?.edit(next.text, next.selection.start)
    }

    fun applyTyped(edit: dev.nitrate.core.writing.TypedEdit) = change(TextFieldValue(edit.text, TextRange(edit.caret)), typed = true)

    // Suggestions for the line being typed (names, places, times of day, transitions); Escape
    // puts them away until the text changes.
    var dismissedAt by remember(docId) { mutableStateOf<String?>(null) }
    val completion = remember(value.text, value.selection, settings.typingHelp, dismissedAt) {
        if (!settings.typingHelp || !value.selection.collapsed || dismissedAt == value.text) null
        else dev.nitrate.core.writing.ScriptAssist.complete(value.text, value.selection.start)
    }

    // Spelling: checked a moment after typing stops, on the device; the script's names and the writer's own words are known.
    val dictionary by produceState<dev.nitrate.core.writing.SpellCheck?>(null, settings.spellCheck) {
        this.value = if (settings.spellCheck) actions.container.writingSync.dictionary() else null
    }
    val ownWords by remember(actions.server.userId) { actions.container.writingSync.words(actions.server.userId) }.collectAsState(emptySet())

    /** A change made from the scene cards or a restore: applied with the cursor kept in place. */
    fun applyOp(op: dev.nitrate.core.writing.TextOperation) {
        val sel = value.selection
        val t = op.apply(value.text)
        change(TextFieldValue(t, TextRange(op.transformIndex(sel.start).coerceIn(0, t.length), op.transformIndex(sel.end).coerceIn(0, t.length))))
    }

    // ---- Story: scenes, lists, map, comments, activity ----
    var tab by remember { mutableStateOf(StoryTab.SCRIPT) }
    // Each part opens at the page last used in it.
    val lastIn = remember { androidx.compose.runtime.mutableStateMapOf<ScriptPart, StoryTab>() }
    val account by actions.container.account.collectAsState()
    val scriptStory = remember(docId, session) { docId?.let { shared.storyFor(it, session, scope) } }
    val story by (scriptStory?.story ?: kotlinx.coroutines.flow.MutableStateFlow(dev.nitrate.core.writing.story.Story())).collectAsState()
    val scenes = remember(value.text) { dev.nitrate.core.writing.story.Outline.scenes(value.text) }
    val known = remember(story, scenes, ownWords) { dev.nitrate.core.writing.SpellCheck.learned(story, scenes) + ownWords }
    val scriptText = value.text
    val spelling by produceState(Pair("", emptyList<IntRange>()), dictionary, scriptText, known) {
        val d = dictionary
        if (d == null) { this.value = "" to emptyList(); return@produceState }
        delay(350)
        this.value = scriptText to kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { d.misspelled(scriptText, known) }
    }
    val misspelled = spelling.second.takeIf { spelling.first == value.text }.orEmpty()
    val misspeltHere = misspelled.firstOrNull { value.selection.collapsed && value.selection.start in it.first..(it.last + 1) }
    val spellingOptions = remember(misspeltHere, spelling) {
        misspeltHere?.let { r -> dictionary?.suggestions(value.text.substring(r.first, r.last + 1), known) }.orEmpty()
    }
    // New headings get their hidden id once the writer has moved off the line.
    LaunchedEffect(value.text) {
        delay(1_500)
        dev.nitrate.core.writing.story.Outline.addIds(value.text, skipAt = value.selection.start)?.let(::applyOp)
    }
    val people by produceState(emptyList<dev.nitrate.core.writing.UserRef>(), docId, linkedId, account) {
        val me = listOfNotNull(account?.let { dev.nitrate.core.writing.UserRef(actions.server.userId.orEmpty(), it.name) })
        this.value = me + (docId?.takeIf { linkedId != null }?.let { id -> runCatching { shared.info(id) }.getOrNull() }
            ?.let { i -> (listOf(i.owner) + i.members).filter { it.id != actions.server.userId } }.orEmpty())
    }
    // The server's history for a synced script, else the one kept on this device.
    val history = remember(docId, linkedId) { docId?.let { shared.history(it) } }
    fun showScene(scene: dev.nitrate.core.writing.story.Scene) {
        tab = StoryTab.SCRIPT
        value = value.copy(selection = TextRange(scene.start))
    }
    val storyCtx = dev.nitrate.android.writing.StoryContext(
        text = value.text, scenes = scenes, story = story, selfId = actions.server.userId, selfName = account?.name ?: stringResource(Res.string.writing_screen_me),
        people = people, changeStory = { scriptStory?.change(it) }, applyText = ::applyOp, openInScript = ::showScene, history = history,
        playReference = { r ->
            // Beside the same title: go to the moment; else play it from there.
            if (playback?.item?.id == r.itemId) playback.seekTo(r.positionMs)
            else scope.launch { runCatching { actions.server.getItem(r.itemId) }.getOrNull()?.let { actions.playFrom(it, r.positionMs) } }
        },
    )
    var commenting by remember { mutableStateOf(false) }
    var jumping by remember { mutableStateOf(false) }
    var bookmarking by remember { mutableStateOf(false) }
    var noting by remember { mutableStateOf<dev.nitrate.core.writing.TableRead.Line?>(null) }
    /** A moment of what's playing beside the script, being saved as a reference: (item, title, position). */
    var savingMoment by remember { mutableStateOf<Triple<String, String, Long>?>(null) }
    // Focus view: only the script, the line being written kept in the middle.
    var focusView by remember { mutableStateOf(false) }
    // The table read (and reading together, in a shared script): the device's voice starts only when it's opened.
    val reader = remember(docId, session) {
        TableReader(actions.container.speech, scope, session?.let { SessionReadingLink(it, actions.server.userId.orEmpty(), scope) })
    }
    DisposableEffect(reader) { onDispose { reader.close() } }
    LaunchedEffect(reader, value.text) { reader.setScript(value.text) }
    val readerState by reader.state.collectAsState()
    // Find and replace: null when closed, else whether it opened for replacing.
    var finding by remember { mutableStateOf<Boolean?>(null) }
    val find = remember { FindState() }
    val editorFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    /** Shows a match in the script: selected, with the script focused so it scrolls there. */
    fun showMatch(r: IntRange) {
        tab = StoryTab.SCRIPT
        value = value.copy(selection = TextRange(r.first, r.last + 1))
        runCatching { editorFocus.requestFocus() }
    }

    // "Who wrote this" (shared scripts): the script coloured by writer.
    var whoWrote by remember(docId) { mutableStateOf(false) }
    var authorship by remember(docId) { mutableStateOf<Pair<String, dev.nitrate.core.writing.story.Attribution>?>(null) }
    LaunchedEffect(whoWrote, docId) {
        while (whoWrote && docId != null) {
            authorship = runCatching { shared.authorship(docId!!) }.getOrNull()
            delay(15_000)
        }
        if (!whoWrote) authorship = null
    }
    val writers = remember(authorship, value.text) {
        authorship?.let { (base, a) ->
            // Typed here since the server's copy: counted as this writer's until the next refresh.
            if (base == value.text) a else runCatching { a.apply(dev.nitrate.core.writing.TextOperation.diff(base, value.text), actions.server.userId.orEmpty(), base) }.getOrNull()
        }
    }

    // Computer transfer: off unless switched on, and off again when the editor closes or the
    // app goes to the background.
    val latestSettings by rememberUpdatedState(settings)
    val transfer = dev.nitrate.mobile.platform.rememberScriptTransfer(store) { latestSettings }
    val transferState by (transfer?.state ?: remember { kotlinx.coroutines.flow.MutableStateFlow(dev.nitrate.mobile.platform.TransferState()) }).collectAsState()
    DisposableEffect(transfer) { onDispose { transfer?.stop() } }
    val transferOffBackground = stringResource(Res.string.writing_screen_transfer_off_background)
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (transfer?.state?.value?.running == true) transfer.stop(dev.nitrate.core.words.Words.plain(transferOffBackground))
    }

    val timing = remember { dev.nitrate.core.writing.SaveTiming { dev.nitrate.android.nowMs() } }

    /** Saves what's written now; false (and says so) when the device couldn't. */
    suspend fun saveNow(id: String): Boolean {
        val text = value.text
        timing.saving()
        return runCatching { store.save(id, text, settings.backupToServer, live = session != null) }
            .onSuccess { if (docId == id) saved = text }
            .onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                status = getString(Res.string.writing_screen_save_failed)
            }.isSuccess
    }

    // Fade In's version being chosen from, rather than a file; and one put off until the script is next opened.
    var fromFadeIn by remember(docId) { mutableStateOf(false) }
    var putOff by remember(docId) { mutableStateOf<String?>(null) }

    suspend fun openNow(id: String) {
        // What was just typed in the script being left is saved first (unless it was just deleted or moved).
        docId?.takeIf { value.text != saved }?.let { if (!saveNow(it)) return }
        val text = store.openEditing(id)
        docId = id
        putOff = null
        saved = text
        // Beside a video, on where the script ends: writing carries on at once.
        value = TextFieldValue(text, if (playback != null) TextRange(text.length) else TextRange.Zero)
        showDocs = false
    }
    fun open(id: String) = scope.launch { openNow(id) }

    // Update from file: the file picked is compared with this script instead of becoming a new one.
    var picking by remember { mutableStateOf(false) }
    var update by remember(docId) { mutableStateOf<ScriptUpdate?>(null) }
    val latestStory by rememberUpdatedState(storyCtx)
    val pickers = rememberFilePickers(
        onOpened = { bytes -> if (picking) scope.launch {
            runCatching {
                val file = Scripts.importText(bytes)
                val merge = latestStory.compareWithFile(file)
                update = ScriptUpdate(file, merge)
            }.onFailure { status = getString(Res.string.writing_screen_import_failed, it.said().toString()) }
        } else scope.launch { runCatching { open(store.create(Scripts.importText(bytes))) }.onFailure { status = getString(Res.string.writing_screen_import_failed, it.said().toString()) } } },
        onResult = { status = it },
    )

    var started by remember { mutableStateOf(false) }
    // Sending to Fade In; [sendAfter] goes once what's new there is in the script, [sendNote] says how it went.
    val sending by (copies?.sending ?: remember { kotlinx.coroutines.flow.MutableStateFlow<String?>(null) }).collectAsState()
    var sendAfter by remember { mutableStateOf<String?>(null) }
    var sendNote by remember { mutableStateOf<dev.nitrate.core.words.Words?>(null) }
    var asNew by remember { mutableStateOf<dev.nitrate.android.writing.FadeInCopies.Outcome.AsNew?>(null) }
    suspend fun sendNow(id: String, new: Boolean = false) {
        if (copies == null) return
        sendAfter = null
        sendNote = null
        if (id == docId && value.text != saved && !saveNow(id)) return
        when (val sent = copies.send(id, settings.backupToServer, new)) {
            is dev.nitrate.android.writing.FadeInCopies.Outcome.AsNew -> asNew = sent
            is dev.nitrate.android.writing.FadeInCopies.Outcome.Waiting -> { if (id != docId) openNow(id); putOff = null; sendAfter = id; showDocs = false; place = WritingPlace.NITRATE }
            is dev.nitrate.android.writing.FadeInCopies.Outcome.Failed -> sendNote = copies.said(sent)
            else -> {
                // Its own line for a moment: saving, just after typing, would write over the status.
                val said = copies.said(sent)
                sendNote = said
                delay(SENT_NOTE_MS)
                if (sendNote == said) sendNote = null
            }
        }
    }
    LaunchedEffect(docId, place) { sendNote = null }
    fun send(id: String, new: Boolean = false) { scope.launch { sendNow(id, new) } }
    asNew?.let { w -> SendAsNewDialog(w.why.text(), onSend = { asNew = null; send(w.id, new = true) }) { asNew = null } }
    // Fade In has something new of this script: in at once when only it changed, else the writer chooses.
    val arrived = docId?.let { waiting[it] }
    val inScript = place == WritingPlace.NITRATE && !showDocs
    LaunchedEffect(arrived, inScript, docId, putOff) {
        val id = docId ?: return@LaunchedEffect
        if (arrived == null || arrived == putOff) return@LaunchedEffect
        scriptStory?.ready()
        repeat(2) { androidx.compose.runtime.withFrameNanos { } }
        val choose = dev.nitrate.android.writing.bringFromFadeIn(arrived) { latestStory }
        if (choose == null) {
            // Not this effect's own: what waits is gone once it's received, which ends the effect.
            scope.launch { if (saveNow(id)) { store.received(id, arrived); if (sendAfter == id) sendNow(id) } }
            status = dev.nitrate.core.words.words("writing_fadein_updated").string()
        } else if (inScript) { fromFadeIn = true; update = ScriptUpdate(arrived, choose) }
    }
    /** How bringing a script in went: on to the copy, or what's in the way. */
    suspend fun brought(outcome: dev.nitrate.android.writing.FadeInCopies.Outcome) {
        val said = copies?.said(outcome)
        when (outcome) {
            is dev.nitrate.android.writing.FadeInCopies.Outcome.Which -> which = outcome
            is dev.nitrate.android.writing.FadeInCopies.Outcome.Failed -> accessNote = said
            is dev.nitrate.android.writing.FadeInCopies.Outcome.Ready -> { openNow(outcome.id); place = WritingPlace.NITRATE; said?.let { status = it.string() } }
            is dev.nitrate.android.writing.FadeInCopies.Outcome.AsNew, is dev.nitrate.android.writing.FadeInCopies.Outcome.Sent -> Unit // Sending's own answers.
            is dev.nitrate.android.writing.FadeInCopies.Outcome.Waiting -> { putOff = null; if (outcome.id != docId) openNow(outcome.id); place = WritingPlace.NITRATE }
        }
    }
    which?.let { w ->
        fun finish(new: Boolean) { which = null; scope.launch { copies?.finish(w, new, settings.backupToServer)?.let { brought(it) } } }
        FromAccessDialog(w.title.text(), onUpdate = { finish(false) }, onNew = { finish(true) }, onSave = null, title = stringResource(Res.string.writing_fadein_which)) { which = null }
    }
    LaunchedEffect(Unit) {
        // Fade In first, where the writer is signed in to it; without a network, Nitrate's own script.
        val first = actions.container.plugins.host.store.current(WritingPlugin.id, WritingSettings())
        val there = fadeInState()
        val fadeIn = dev.nitrate.mobile.platform.showsFadeInAccess && first.opensInFadeIn && there.signedIn
        place = if (fadeIn && there.online) WritingPlace.FADE_IN else WritingPlace.NITRATE
        if (fadeIn && !there.online) status = getString(Res.string.writing_screen_offline)
        if (first.backupToServer) {
            store.flushPending()
            store.restore().takeIf { it > 0 }?.let { status = getString(Res.string.writing_screen_restored, it) }
        }
        // Nothing is made here for someone who writes in Fade In.
        store.docs.value.firstOrNull()?.id?.let { openNow(it) }
        started = true
        // Opened beside a video to write: the script has focus.
        if (playback != null && place == WritingPlace.NITRATE) { androidx.compose.runtime.withFrameNanos { }; runCatching { editorFocus.requestFocus() } }
    }
    // The script itself is on screen and there is none yet: a new one.
    LaunchedEffect(started, place, showDocs, docId) { if (started && place == WritingPlace.NITRATE && !showDocs && docId == null) openNow(store.create()) }
    // Today's writing, counted on every device the writer uses (each device's days synced), and the goal, synced too.
    val writingSync = actions.container.writingSync
    val userId = actions.server.userId
    val goal by remember(userId) { writingSync.goal(userId) }.collectAsState(dev.nitrate.core.writing.WritingGoal())
    val allDays by remember(userId) { writingSync.days(userId) }.collectAsState(emptyList())
    fun today() = dev.nitrate.android.nowMs().let { dev.nitrate.core.writing.WritingGoals.dayOf(it + dev.nitrate.mobile.platform.timeZoneOffsetMsAt(it)) }
    val todayWritten = (allDays.lastOrNull { it.day == today() } ?: dev.nitrate.core.writing.WritingDay(today())) + typedToday.pending
    DisposableEffect(Unit) { onDispose { typedToday.take().takeIf { !it.isEmpty }?.let { w -> store.addWrittenLater(today(), w) } } }

    // Autosave shortly after typing stops; back up a little later.
    LaunchedEffect(value.text, docId) {
        val id = docId ?: return@LaunchedEffect
        if (value.text == saved) return@LaunchedEffect
        delay(timing.changed())
        typedToday.take().takeIf { !it.isEmpty }?.let { store.addWritten(today(), it) }
        if (!saveNow(id)) return@LaunchedEffect
        status = getString(Res.string.writing_screen_saved)
        if (settings.backupToServer) {
            delay(5_000)
            status = if (store.backUp(id)) getString(Res.string.writing_screen_saved_backed_up) else getString(Res.string.writing_screen_saved_backup_waiting)
        }
    }

    // Leaving the editor, or the app going to the background: what's written is saved without waiting.
    val leaving by rememberUpdatedState {
        docId?.let { id -> if (value.text != saved || store.pendingCount > 0) store.saveLater(id, value.text, settings.backupToServer, live = session != null) }
    }
    // Fade In left, for Nitrate or altogether: the copies here catch up with it.
    val follow by rememberUpdatedState { if (settings.followsFadeIn) copies?.left(settings.backupToServer) }
    val inFadeIn by rememberUpdatedState(access)
    val openId by rememberUpdatedState(docId)
    LaunchedEffect(started, access) { if (started && !access) { follow(); accessNote = null } }
    DisposableEffect(Unit) { onDispose { leaving(); store.closeEditing(openId); if (inFadeIn) follow() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { leaving(); if (inFadeIn) follow() }

    // Downloaded on a computer from the transfer page: another app has this version now.
    LaunchedEffect(Unit) {
        store.downloads.collect { (id, text) -> if (id == docId) latestStory.noteExported(text) else store.noteExported(id, text) }
    }

    // Two devices changed the same script: say that both versions are here.
    val copiesKept by store.copiesKept.collectAsState()
    val copiesBefore = remember { copiesKept }
    LaunchedEffect(copiesKept) { if (copiesKept > copiesBefore) status = getString(Res.string.writing_screen_copy_kept) }

    fun convert(element: Element) = applyTyped(dev.nitrate.core.writing.ScriptAssist.convert(value.text, value.selection.start, element))

    val colors = MaterialTheme.colorScheme
    val textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 15.sp, lineHeight = 22.sp, color = colors.onSurface)
    // How many characters fit across the script, for laying it out as a page.
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val characterWidth = remember(measurer, textStyle) { measurer.measure("0".repeat(20), textStyle).size.width / 20f }
    var columns by remember { mutableStateOf(0) }
    fun measured(l: androidx.compose.ui.text.TextLayoutResult) { columns = (l.layoutInput.constraints.maxWidth / characterWidth).toInt() }
    val highlight = remember(colors, others, writers, misspelled, columns) {
        FountainHighlight(colors.primary, colors.secondary, colors.onSurfaceVariant, others.map { it.cursor }, colors.primary.copy(alpha = 0.55f), writers, misspelled, colors.error, columns)
    }

    if (sharing) docId?.let { id -> ShareScriptDialog(shared, id, onMessage = { status = it }) { sharing = false } }
    if (commenting) LineCommentDialog(storyCtx, value.selection.start) { commenting = false }
    update?.let { u ->
        ScriptUpdateDialog(u, title = stringResource(if (fromFadeIn) Res.string.writing_fadein_review else Res.string.writing_update_title), onUpdate = { draftName, done, choose ->
            storyCtx.updateFromFile(u.merge, u.file, draftName, choose = choose)
            update = null
            status = done
            if (fromFadeIn) {
                fromFadeIn = false; putOff = u.file
                docId?.let { id -> scope.launch { if (saveNow(id)) { store.received(id, u.file); if (sendAfter == id) sendNow(id) } } }
            }
        }) { if (fromFadeIn) { putOff = u.file; sendAfter = null }; fromFadeIn = false; update = null }
    }
    if (jumping) JumpDialog(storyCtx, onGo = { at -> jumping = false; tab = StoryTab.SCRIPT; showDocs = false; value = value.copy(selection = TextRange(at)); runCatching { editorFocus.requestFocus() } }) { jumping = false }
    if (bookmarking) BookmarkDialog(storyCtx, value.selection.start) { bookmarking = false }
    noting?.let { line -> TableNoteDialog(storyCtx, line) { noting = null } }
    savingMoment?.let { (item, title, at) -> ReferenceDialog(storyCtx, item, title, at, value.selection.start) { savingMoment = null } }
    if (showTransfer) {
        TransferDialog(transferState, onToggle = { on -> if (on) transfer?.start() else transfer?.stop() }, onDismiss = { showTransfer = false })
    }
    fromAccess?.let { bytes ->
        fun read(then: suspend (String) -> Unit) {
            fromAccess = null
            place = WritingPlace.NITRATE
            scope.launch {
                runCatching { then(Scripts.importText(bytes)) }.onFailure { status = getString(Res.string.writing_screen_import_failed, it.said().toString()) }
            }
        }
        FromAccessDialog(
            openTitle = Scripts.shownTitle(value.text).text(),
            onUpdate = { read { file -> update = ScriptUpdate(file, latestStory.compareWithFile(file)) } },
            onNew = { read { file -> open(store.create(file)) } },
            onSave = { fromAccess = null; pickers.save(Scripts.fileName(runCatching { Scripts.importText(bytes) }.getOrDefault(""), ExportFormat.FADE_IN), ExportFormat.FADE_IN.mime, bytes) },
        ) { fromAccess = null }
    }
    fun saveMoment(playing: dev.nitrate.core.model.MediaItem) { savingMoment = Triple(playing.id, playing.spokenTitle, playback?.positionMs ?: 0L) }
    // A phone sideways with its keyboard up: the few lines left are the script's.
    var cramped by remember { mutableStateOf(false) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    Row(modifier.fillMaxSize().imePadding().onSizeChanged { cramped = it.height > 0 && with(density) { it.height.toDp() } < CRAMPED }) {
    Column(Modifier.weight(1f).fillMaxHeight()) {
        picture?.takeIf { !it.beside }?.let { PictureStrip(it, playback, ::saveMoment) }
        if (!pane) Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
        /** Leaves the script for Fade In, or opens it in the browser where it can't be shown here. */
        fun toFadeIn() {
            if (dev.nitrate.mobile.platform.showsFadeInAccess) { leaving(); showDocs = false; place = WritingPlace.FADE_IN } else platformActions.openUrl(dev.nitrate.core.writing.FadeInAccess.URL)
        }
        val switch: @Composable () -> Unit = {
            PlaceSwitch(access, onFadeIn = ::toFadeIn, onNitrate = {
                // From a script in Fade In to its own copy, where it has one.
                val copy = copies?.takeIf { access }?.copyOfOpen()?.takeIf { it != docId }
                if (copy == null) { showDocs = false; place = WritingPlace.NITRATE } else scope.launch { openNow(copy); place = WritingPlace.NITRATE }
            })
        }
        val scripts: @Composable () -> Unit = {
            IconButton(onClick = { showDocs = access || !showDocs; place = WritingPlace.NITRATE }) { Icon(Icons.AutoMirrored.Filled.List, stringResource(Res.string.writing_screen_documents)) }
        }
        val leave: @Composable () -> Unit = {
            if (onBack != null) IconButton(onClick = onBack) { Icon(if (pane) Icons.Default.Close else Icons.AutoMirrored.Filled.ArrowBack, if (pane) stringResource(Res.string.writing_screen_close_writing) else stringResource(Res.string.writing_screen_back)) }
        }
        if (place == null) return@Column
        // Back is the script first, from its other pages and the list of scripts.
        dev.nitrate.mobile.platform.PlatformBackHandler(enabled = !access && docId != null && (showDocs || tab != StoryTab.SCRIPT)) { if (showDocs) showDocs = false else tab = StoryTab.SCRIPT }
        if (access) {
            if (!cramped) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                leave()
                switch()
                Spacer(Modifier.weight(1f))
                headerActions()
                if (copies != null) {
                    val whole = stringResource(Res.string.writing_fadein_bring)
                    TextButton(enabled = !bringing, onClick = { accessNote = null; scope.launch { brought(copies.bringOpen(settings.backupToServer)) } }, modifier = Modifier.semantics { contentDescription = whole }) {
                        Text(stringResource(if (bringing) Res.string.writing_fadein_bringing else Res.string.writing_fadein_bring_short), maxLines = 1)
                    }
                }
                scripts()
            }
            accessNote?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 6.dp)) }
            dev.nitrate.mobile.platform.FadeInAccessPage(actions.server.currentAccountKey.orEmpty(), Modifier.weight(1f).fillMaxWidth()) { fromAccess = it }
            return@Column
        }
        val sendWords = stringResource(if (sending != null && sending == docId) Res.string.writing_fadein_sending else Res.string.writing_fadein_send)
        // What's written here isn't in Fade In yet: sending it is a press away.
        val changedHere by produceState(false, story, saved, docId, pairs) { this.value = docId in pairs && dev.nitrate.android.writing.changedSinceFadeIn(story, saved) }
        val sendButton: @Composable () -> Unit = {
            if (copies != null && !showDocs && (changedHere || (sending != null && sending == docId))) TextButton(enabled = sending == null, onClick = { docId?.let { send(it) } }) { Text(sendWords, maxLines = 1) }
        }
        // The script's name and state: beside the switch where there's room, else under it.
        val about: @Composable (Modifier) -> Unit = { at ->
            // The list of scripts isn't about the one open.
            if (showDocs) Text(stringResource(Res.string.writing_screen_documents), style = MaterialTheme.typography.titleMedium, modifier = at) else Column(at) {
                Text(Scripts.shownTitle(value.text).text(), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val sharedNote = when {
                    session == null -> ""
                    sessionStatus == dev.nitrate.core.writing.SharedScriptSession.Status.OFFLINE -> " · " + stringResource(Res.string.writing_screen_shared_offline)
                    others.isNotEmpty() -> " · " + stringResource(Res.string.writing_screen_with_others, others.joinToString { it.userName })
                    sessionPending -> " · " + stringResource(Res.string.writing_screen_sending)
                    else -> docs.firstOrNull { it.id == docId }?.let { " · " + it.placeLabel.text() }.orEmpty()
                }
                val goalNote = if (goal.goal > 0) " · " + goalProgress(todayWritten, goal.goal, goal.unit) else ""
                Text(
                    stringResource(Res.string.writing_screen_words_pages, Fountain.wordCount(value.text), dev.nitrate.mobile.platform.formatDecimal(Fountain.estimatePages(value.text).toDouble(), 1)) + "$goalNote$sharedNote${if (status.isNotEmpty()) " · $status" else ""}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!focusView && !cramped) androidx.compose.foundation.layout.BoxWithConstraints {
            val roomy = maxWidth >= ROOMY
            Column {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = if (pane) 4.dp else 0.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    leave()
                    switch()
                    if (roomy) about(Modifier.weight(1f).padding(start = 16.dp)) else Spacer(Modifier.weight(1f))
                    if (roomy) sendButton()
                    headerActions()
                    scripts()
                    if (!showDocs) androidx.compose.foundation.layout.Box {
                        IconButton(onClick = { exports = false; menu = true }) { Icon(Icons.Default.MoreVert, stringResource(Res.string.writing_screen_more)) }
                        ScriptMenu(menu, onDismiss = { menu = false }) {
                            fun export(format: ExportFormat, print: RevisionPrint = RevisionPrint.MARKED) {
                                menu = false
                                val text = value.text
                                if (format != ExportFormat.PDF) storyCtx.noteExported(text)
                                scope.launch { pickers.save(Scripts.fileName(text, format), format.mime, ScriptExports.bytes(format, text, settings, story, print)) }
                            }
                            if (exports) {
                                heading(Res.string.writing_screen_export)
                                item(Res.string.writing_export_pdf) { export(ExportFormat.PDF) }
                                if (story.revision() != null) {
                                    item(Res.string.writing_export_pdf_revised_pages) { export(ExportFormat.PDF, RevisionPrint.REVISED_PAGES) }
                                    item(Res.string.writing_export_pdf_clean) { export(ExportFormat.PDF, RevisionPrint.CLEAN) }
                                }
                                item(Res.string.writing_export_fdx) { export(ExportFormat.FINAL_DRAFT) }
                                item(Res.string.writing_export_fadein) { export(ExportFormat.FADE_IN) }
                                item(Res.string.writing_export_fountain) { export(ExportFormat.FOUNTAIN) }
                            } else {
                                heading(Res.string.writing_menu_write)
                                item(Res.string.writing_screen_find) { menu = false; tab = StoryTab.SCRIPT; finding = true }
                                item(Res.string.writing_screen_jump) { menu = false; jumping = true }
                                item(Res.string.writing_screen_focus_view) { menu = false; tab = StoryTab.SCRIPT; focusView = true }
                                heading(Res.string.writing_menu_share)
                                if (copies != null) DropdownMenuItem(enabled = sending == null, text = { Text(sendWords) }, onClick = { menu = false; docId?.let { send(it) } })
                                if (sharedOn) item(if (linkedId != null) Res.string.writing_screen_sharing else Res.string.writing_screen_share_with_people) { menu = false; sharing = true }
                                item(Res.string.writing_menu_export) { exports = true }
                                item(Res.string.writing_update_menu) { menu = false; picking = true; pickers.open() }
                            }
                        }
                    }
                }
                if (!roomy) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, bottom = 4.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    about(Modifier.weight(1f))
                    sendButton()
                }
                sendNote?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 6.dp)) }
            }
        }

        if (!showDocs && !focusView && !cramped) {
            fun pages(part: ScriptPart) = StoryTab.entries.filter { it.part == part && (it != StoryTab.ACTIVITY || history != null) }
            TaskTabs(ScriptPart.entries.map { stringResource(it.label) }, tab.part.ordinal, onSelect = { i ->
                val part = ScriptPart.entries[i]
                if (part != tab.part) tab = lastIn[part]?.takeIf { it in pages(part) } ?: pages(part).first()
            }, edge = 8.dp)
            pages(tab.part).takeIf { it.size > 1 }?.let { inPart ->
                LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(inPart) { page -> FilterChip(page == tab, { tab = page; lastIn[page.part] = page }, label = { Text(stringResource(page.label)) }) }
                }
            }
        }
        if (showDocs) {
            LazyColumn(Modifier.weight(1f)) {
                item(key = "begin") {
                    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { AssistChip(onClick = { scope.launch { open(store.create()) } }, label = { Text(stringResource(Res.string.writing_screen_new_script)) }) }
                        item { AssistChip(onClick = { picking = false; pickers.open() }, label = { Text(stringResource(Res.string.writing_scripts_from_file)) }) }
                        if (transfer != null) item { AssistChip(onClick = { showTransfer = true }, label = { Text(stringResource(if (transferState.running) Res.string.writing_scripts_from_computer_on else Res.string.writing_scripts_from_computer)) }) }
                    }
                }
                if (sharedOn) item(key = "shared-with-you") {
                    SharedWithYou(shared, docs.mapNotNull { it.sharedId }.toSet()) { s ->
                        scope.launch { runCatching { open(shared.open(s.id)) }.onFailure { status = getString(Res.string.writing_screen_open_failed, it.said().toString()) } }
                    }
                }
                items(docs, key = { it.id }) { doc ->
                    var confirm by remember { mutableStateOf(false) }
                    var actions by remember { mutableStateOf(false) }
                    val pair = pairs[doc.id]
                    val changedHere by produceState(false, doc.id, doc.modifiedMs, pair, story) { this.value = pair != null && if (doc.id == docId) dev.nitrate.android.writing.changedSinceFadeIn(story, saved) else store.changedHere(doc.id) }
                    ListItem(
                        modifier = Modifier.clickable { open(doc.id) },
                        headlineContent = { Text(doc.shownTitle.text()) },
                        supportingContent = {
                            Column {
                                Text(stringResource(Res.string.writing_screen_place_when, doc.placeLabel.text(), dev.nitrate.mobile.platform.formatDateTime(doc.modifiedMs)))
                                if (pair != null) Text(dev.nitrate.android.writing.FadeInCopies.note(doc.id in waiting, changedHere, dev.nitrate.mobile.platform.formatDateTime(pair.broughtMs)).text(), color = if (doc.id in waiting) accentColor() else Color.Unspecified)
                            }
                        },
                        trailingContent = {
                            if (confirm) {
                                TextButton(onClick = {
                                    scope.launch {
                                        store.delete(doc.id, settings.backupToServer)
                                        if (doc.id == docId) open(store.docs.value.firstOrNull()?.id ?: store.create())
                                    }
                                }) { Text(stringResource(Res.string.writing_screen_delete), color = colors.error) }
                            } else androidx.compose.foundation.layout.Box {
                                IconButton(onClick = { actions = true }) { Icon(Icons.Default.MoreVert, stringResource(Res.string.writing_screen_script_actions)) }
                                ScriptActionsMenu(actions, doc, shared, onDismiss = { actions = false }, onDelete = { confirm = true }, onMessage = { status = it }, onSend = if (copies != null) ({ send(doc.id) }) else null) { moved ->
                                    if (moved && doc.id == docId) scope.launch { open(store.docs.value.firstOrNull()?.id ?: store.create()) }
                                }
                            }
                        },
                    )
                }
                item(key = "fade-in") {
                    FadeInSection(
                        signedIn = remember { fadeInState() }.signedIn, opensFirst = settings.opensInFadeIn, onOpen = ::toFadeIn,
                        onOpensFirst = { on -> scope.launch { actions.container.plugins.host.store.update(WritingPlugin.id, WritingSettings()) { it.copy(opensInFadeIn = on) } } },
                        follows = settings.followsFadeIn,
                        onFollows = { on -> scope.launch { actions.container.plugins.host.store.update(WritingPlugin.id, WritingSettings()) { it.copy(followsFadeIn = on) } } },
                        onTvSignIn = { tvSignIn = true }.takeIf { tvSignInOffered },
                    )
                }
                if (deleted.isNotEmpty()) item(key = "deleted-heading") {
                    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp)) {
                        Text(stringResource(Res.string.writing_screen_deleted_heading), style = MaterialTheme.typography.labelLarge, color = accentColor())
                        Text(stringResource(Res.string.writing_screen_deleted_note, dev.nitrate.android.writing.WritingStore.DELETED_KEPT_DAYS), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
                items(deleted, key = { "deleted-" + it.id }) { gone ->
                    var confirm by remember { mutableStateOf(false) }
                    ListItem(
                        headlineContent = { Text(gone.shownTitle.text()) },
                        supportingContent = { Text(dev.nitrate.mobile.platform.formatDateTime(gone.deletedMs)) },
                        trailingContent = {
                            Row {
                                TextButton(onClick = { scope.launch { store.undelete(gone.id, settings.backupToServer)?.let { open(it) } } }) { Text(stringResource(Res.string.writing_screen_deleted_restore)) }
                                TextButton(onClick = { if (confirm) scope.launch { store.deleteForGood(gone.id) } else confirm = true }) {
                                    Text(stringResource(if (confirm) Res.string.writing_screen_deleted_confirm else Res.string.writing_screen_deleted_remove), color = colors.error)
                                }
                            }
                        },
                    )
                }
            }
        } else if (tab == StoryTab.SCENES) {
            ScenesPanel(storyCtx, Modifier.weight(1f))
        } else if (tab == StoryTab.LISTS) {
            ListsPanel(storyCtx, Modifier.weight(1f))
        } else if (tab == StoryTab.MAP) {
            MapPanel(storyCtx, Modifier.weight(1f))
        } else if (tab == StoryTab.DRAFTS) {
            DraftsPanel(storyCtx, today(), onExport = { text, format ->
                scope.launch { pickers.save(Scripts.fileName(text, format), format.mime, ScriptExports.bytes(format, text, settings, null, RevisionPrint.CLEAN)) }
            }, modifier = Modifier.weight(1f))
        } else if (tab == StoryTab.REPORTS) {
            ReportsPanel(storyCtx, GoalView(goal.goal, goal.unit, allDays.filter { it.day != today() } + todayWritten, today()) { amount, unit ->
                scope.launch { writingSync.setGoal(userId, dev.nitrate.core.writing.WritingGoal(amount, unit)) }
            }, Modifier.weight(1f))
        } else if (tab == StoryTab.TABLE_READ) {
            TableReadPanel(
                reader, together = session != null, modifier = Modifier.weight(1f),
                onNote = if (scenes.any { it.id != null }) { line -> noting = line } else null,
                noted = remember(readerState.lines, story, value.text) { notedLines(storyCtx, readerState.lines) },
            )
        } else if (tab == StoryTab.ACTIVITY) {
            ActivityPanel(storyCtx, Modifier.weight(1f))
        } else {
            val chips: @Composable () -> Unit = {
                LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ELEMENTS) { (label, element) -> AssistChip(onClick = { convert(element) }, label = { Text(stringResource(label)) }) }
                    // A comment on the line being written (kept on its scene, quoting the line).
                    item { AssistChip(onClick = { commenting = true }, enabled = scenes.any { it.start <= value.selection.start && it.id != null }, label = { Text(stringResource(Res.string.writing_screen_comment)) }) }
                    item { AssistChip(onClick = { bookmarking = true }, enabled = scenes.any { it.start <= value.selection.start && it.id != null }, label = { Text(stringResource(Res.string.writing_screen_bookmark)) }) }
                    // Beside a video: save the moment playing as a reference for the script.
                    playback?.item?.takeIf { picture == null }?.let { playing ->
                        item {
                            AssistChip(onClick = { saveMoment(playing) }, label = { Text(stringResource(Res.string.writing_screen_save_moment)) })
                        }
                    }
                    if (history != null) item { FilterChip(whoWrote, { whoWrote = !whoWrote }, label = { Text(stringResource(Res.string.writing_screen_who_wrote)) }) }
                    // Someone leading a table read of this script: one tap to see it and join.
                    readerState.offers.firstOrNull()?.let { o -> item { AssistChip(onClick = { tab = StoryTab.TABLE_READ }, label = { Text(stringResource(Res.string.writing_screen_reading_offer, o.name)) }) } }
                }
            }
            // Upright beside a video they sit under the script, just above the keyboard.
            val chipsBelow = picture != null && !picture.beside
            if (!focusView && !chipsBelow) chips()
            if (whoWrote && !focusView) {
                val names = people.associate { it.id to it.name }
                Row(Modifier.padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    (writers?.shares()?.keys ?: emptySet()).forEach { id ->
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            androidx.compose.foundation.layout.Box(Modifier.size(10.dp).background(Color(dev.nitrate.core.writing.story.StoryColors.writer(id)), androidx.compose.foundation.shape.CircleShape))
                            Text(" " + (names[id] ?: stringResource(Res.string.writing_screen_someone)), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    if (writers == null) Text(stringResource(Res.string.writing_screen_working_out_writers), style = MaterialTheme.typography.labelSmall)
                }
            }
            finding?.let { replacing ->
                FindBar(
                    find, value.text, value.selection, replacing,
                    onSelect = ::showMatch,
                    onReplace = { t, caret -> change(TextFieldValue(t, TextRange(caret))) },
                    onClose = { finding = null; runCatching { editorFocus.requestFocus() } },
                )
            }
            val editorKeys = Modifier
                    .focusRequester(editorFocus)
                    .onPreviewKeyEvent { event ->
                        // While finding: F3 (Shift+F3 back) goes on, Enter on a found match goes to the next, Escape closes.
                        if (finding != null && event.type == KeyEventType.KeyDown && !event.isCtrlPressed) {
                            val onMatch = find.q.query.isNotEmpty() && dev.nitrate.core.writing.FindReplace.find(value.text, find.q).any { it.first == value.selection.min && it.last + 1 == value.selection.max }
                            when {
                                event.key == Key.F3 || (event.key == Key.Enter && onMatch) -> { find.step(value.text, value.selection, event.isShiftPressed)?.let(::showMatch); return@onPreviewKeyEvent true }
                                event.key == Key.Escape && completion == null -> { finding = null; return@onPreviewKeyEvent true }
                            }
                        }
                        if (event.type == KeyEventType.KeyDown && !event.isCtrlPressed) {
                            when {
                                event.key == Key.F11 -> { focusView = !focusView; return@onPreviewKeyEvent true }
                                event.key == Key.Escape && focusView && completion == null && finding == null -> { focusView = false; return@onPreviewKeyEvent true }
                            }
                        }
                        if (event.type == KeyEventType.KeyDown && settings.typingHelp && !event.isCtrlPressed) {
                            when (event.key) {
                                // Tab takes the first suggestion, else changes what the line is (Shift+Tab the other way).
                                Key.Tab -> {
                                    val c = completion
                                    if (c != null && !event.isShiftPressed) { applyTyped(c.apply(value.text, c.options.first())); return@onPreviewKeyEvent true }
                                    val cycled = dev.nitrate.core.writing.ScriptAssist.cycle(value.text, value.selection.start, event.isShiftPressed)
                                    if (cycled != null) { applyTyped(cycled); return@onPreviewKeyEvent true }
                                    return@onPreviewKeyEvent false
                                }
                                Key.Escape -> if (completion != null) { dismissedAt = value.text; return@onPreviewKeyEvent true }
                                else -> Unit
                            }
                        }
                        if (event.type != KeyEventType.KeyDown || !event.isCtrlPressed) return@onPreviewKeyEvent false
                        ELEMENT_KEYS[event.key]?.let { convert(it); return@onPreviewKeyEvent true }
                        when (event.key) {
                            Key.S -> { docId?.let { id -> scope.launch { if (saveNow(id)) status = getString(Res.string.writing_screen_saved) } }; true }
                            Key.N -> { scope.launch { open(store.create()) }; true }
                            Key.O -> { showDocs = true; true }
                            Key.F -> { finding = false; true }
                            Key.H -> { finding = true; true }
                            Key.G -> { jumping = true; true }
                            Key.B -> { if (scenes.any { it.start <= value.selection.start && it.id != null }) bookmarking = true; true }
                            Key.K -> { playback?.togglePlay(); playback != null }
                            Key.J -> { playback?.seekBy(-10_000); playback != null }
                            Key.L -> { playback?.seekBy(30_000); playback != null }
                            else -> false
                        }
                    }
            if (focusView) {
                FocusEditor(
                    value, onValueChange = { change(it, typed = true) }, highlight, textStyle, colors.primary, editorKeys,
                    goal = goal.goal, progress = if (goal.goal > 0) (todayWritten.amount(goal.unit) / goal.goal).toFloat() else 0f,
                    onLeave = { focusView = false; runCatching { editorFocus.requestFocus() } },
                    modifier = Modifier.weight(1f),
                    onLayout = ::measured,
                )
            } else BasicTextField(
                value = value,
                onValueChange = { change(it, typed = true) },
                readOnly = docId == null,
                onTextLayout = ::measured,
                visualTransformation = highlight,
                textStyle = textStyle,
                cursorBrush = SolidColor(colors.primary),
                modifier = Modifier.weight(1f).fillMaxWidth().padding(if (pane) 8.dp else 12.dp)
                    .background(colors.surfaceContainer, MaterialTheme.shapes.medium).padding(14.dp)
                    .then(editorKeys),
            )
            // A misspelt word at the cursor: its corrections, or adding it to the writer's words.
            if (completion == null && misspeltHere != null) {
                val word = value.text.substring(misspeltHere.first, misspeltHere.last + 1)
                LazyRow(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(spellingOptions) { option ->
                        SuggestionChip(onClick = {
                            change(TextFieldValue(value.text.replaceRange(misspeltHere.first, misspeltHere.last + 1, option), TextRange(misspeltHere.first + option.length)), typed = true)
                        }, label = { Text(option) })
                    }
                    if (spellingOptions.isEmpty()) item { Text(stringResource(Res.string.spelling_none), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp)) }
                    item { AssistChip(onClick = { scope.launch { writingSync.addWord(userId, word) } }, label = { Text(stringResource(Res.string.spelling_add, word)) }) }
                }
            }
            // Suggestions sit under the script, just above the keyboard.
            completion?.let { c ->
                LazyRow(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(c.options) { option ->
                        SuggestionChip(onClick = { applyTyped(c.apply(value.text, option)) }, label = { Text(option.removeSuffix(" - ").trim()) })
                    }
                }
            }
            if (!focusView && chipsBelow) chips()
        }
    }
    picture?.takeIf { it.beside }?.let { spot ->
        PictureColumn(spot, playback, scenes, value.selection.start, ::saveMoment) { scene -> showDocs = false; place = WritingPlace.NITRATE; showScene(scene); runCatching { editorFocus.requestFocus() } }
    }
    }
}

/** Shorter than this, the header and tabs make way for the script. */
private val CRAMPED = 300.dp

/** From this width, the script's name fits beside the switch between Fade In and Nitrate. */
private val ROOMY = 600.dp

/**
 * A script's actions in the documents list: move it to another account's server (it's then that
 * account's, and synced there when that account is in use), keep it on this device only, delete.
 */
@Composable
private fun ScriptActionsMenu(
    expanded: Boolean,
    doc: dev.nitrate.core.writing.WritingDoc,
    shared: dev.nitrate.android.writing.SharedWriting,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    onMessage: (String) -> Unit,
    /** Sends it to Fade In; null where that isn't possible. */
    onSend: (() -> Unit)?,
    onMoved: (Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val options by produceState(emptyList<dev.nitrate.android.writing.SharedWriting.SyncOption>(), expanded) {
        if (expanded) this.value = runCatching { shared.syncOptions() }.getOrDefault(emptyList())
    }
    var confirmMove by remember { mutableStateOf<dev.nitrate.android.writing.SharedWriting.SyncOption?>(null) }
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (onSend != null) DropdownMenuItem(text = { Text(stringResource(Res.string.writing_fadein_send)) }, onClick = { onDismiss(); onSend() })
        // Someone else's script can't be moved (it's theirs); the owner's shared one stops being shared.
        if (doc.ownerName == null) {
            options.filter { it.account.key != shared.accountKey }.forEach { o ->
                DropdownMenuItem(
                    text = { Text(stringResource(Res.string.writing_screen_move_to_account, o.account.serverName, o.account.userName)) },
                    onClick = { onDismiss(); confirmMove = o },
                )
            }
            if (doc.sharedId != null) DropdownMenuItem(text = { Text(stringResource(Res.string.writing_screen_keep_on_device)) }, onClick = {
                onDismiss()
                scope.launch {
                    runCatching { shared.move(doc.id, null) }
                        .onSuccess { onMessage(getString(Res.string.writing_screen_kept_on_device)) }
                        .onFailure { onMessage(getString(Res.string.writing_screen_failed, it.said().toString())) }
                }
            })
        }
        DropdownMenuItem(text = { Text(stringResource(Res.string.writing_screen_delete_ellipsis)) }, onClick = { onDismiss(); onDelete() })
    }
    confirmMove?.let { o ->
        NitrateDialog(
            onDismissRequest = { confirmMove = null },
            title = { Text(stringResource(Res.string.writing_screen_move_title, o.account.serverName)) },
            text = {
                Text(
                    when {
                        doc.sharedId != null && doc.isShared -> stringResource(Res.string.writing_screen_move_text_removed_others, o.account.userName)
                        doc.sharedId != null -> stringResource(Res.string.writing_screen_move_text_removed, o.account.userName)
                        doc.isShared -> stringResource(Res.string.writing_screen_move_text_others, o.account.userName)
                        else -> stringResource(Res.string.writing_screen_move_text, o.account.userName)
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmMove = null
                    scope.launch {
                        runCatching { shared.move(doc.id, o.account.key) }
                            .onSuccess { onMessage(getString(Res.string.writing_screen_moved_to, o.account.serverName)); onMoved(true) }
                            .onFailure { onMessage(getString(Res.string.writing_screen_move_failed, it.said().toString())) }
                    }
                }) { Text(stringResource(Res.string.writing_screen_move)) }
            },
            dismissButton = { TextButton(onClick = { confirmMove = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}

/** The editor's tabs: the script itself, then its story. */
private enum class StoryTab(val label: StringResource, val part: ScriptPart) {
    SCRIPT(Res.string.writing_screen_tab_script, ScriptPart.SCRIPT),
    SCENES(Res.string.writing_screen_tab_scenes, ScriptPart.PLAN), LISTS(Res.string.writing_screen_tab_lists, ScriptPart.PLAN), MAP(Res.string.writing_screen_tab_map, ScriptPart.PLAN),
    TABLE_READ(Res.string.writing_screen_tab_table_read, ScriptPart.REVIEW), DRAFTS(Res.string.writing_screen_tab_drafts, ScriptPart.REVIEW),
    REPORTS(Res.string.writing_screen_tab_reports, ScriptPart.REVIEW), ACTIVITY(Res.string.writing_screen_tab_activity, ScriptPart.REVIEW),
}

/** The script's three parts, as TV's Tools groups them too. */
private enum class ScriptPart(val label: StringResource) {
    SCRIPT(Res.string.writing_screen_tab_script), PLAN(Res.string.writing_screen_tab_plan), REVIEW(Res.string.writing_screen_tab_review),
}

private class ScriptMenuScope {
    @Composable fun heading(words: StringResource) = Text(stringResource(words), style = MaterialTheme.typography.labelLarge, color = accentColor(), modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 2.dp))
    @Composable fun item(words: StringResource, onClick: () -> Unit) = DropdownMenuItem(text = { Text(stringResource(words)) }, onClick = onClick)
}

/** What's done with the open script, under headings. */
@Composable
private fun ScriptMenu(open: Boolean, onDismiss: () -> Unit, content: @Composable ScriptMenuScope.() -> Unit) =
    DropdownMenu(expanded = open, onDismissRequest = onDismiss) { remember { ScriptMenuScope() }.content() }

/** What the writer has typed since it was last added to the day's count. */
private class WrittenSoFar {
    var pending by mutableStateOf(dev.nitrate.core.writing.Written.NONE)
        private set
    fun add(w: dev.nitrate.core.writing.Written) { pending += w }
    fun take(): dev.nitrate.core.writing.Written = pending.also { pending = dev.nitrate.core.writing.Written.NONE }
}

/** A comment on the line at the cursor, kept on its scene with the line quoted. */
@Composable
private fun LineCommentDialog(ctx: dev.nitrate.android.writing.StoryContext, cursor: Int, onDismiss: () -> Unit) {
    val scene = ctx.scenes.lastOrNull { it.start <= cursor && it.id != null } ?: return onDismiss()
    val lineStart = ctx.text.lastIndexOf('\n', (cursor - 1).coerceAtLeast(0)).let { if (it < 0 || cursor == 0) 0 else it + 1 }
    val lineEnd = ctx.text.indexOf('\n', cursor).let { if (it < 0) ctx.text.length else it }
    val line = dev.nitrate.core.writing.story.Outline.stripMarkers(ctx.text.substring(lineStart, lineEnd)).trim()
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(scene.heading, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = { Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) { CommentThread(ctx, "scene:${scene.id}", quote = line.takeIf { it.isNotEmpty() }) } },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.writing_screen_done)) } },
    )
}

/** Switches the computer transfer page on or off and shows where to find it. */
@Composable
fun TransferDialog(state: dev.nitrate.mobile.platform.TransferState, onToggle: (Boolean) -> Unit, onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.writing_scripts_from_computer)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    Modifier.fillMaxWidth().clickable { onToggle(!state.running) }.padding(vertical = 4.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                ) {
                    Text(stringResource(Res.string.writing_screen_transfer_page), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(checked = state.running, onCheckedChange = null)
                }
                when {
                    state.running && state.address != null -> {
                        Text(stringResource(Res.string.writing_screen_transfer_open), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            state.address!!,
                            style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable { clipboard.setText(AnnotatedString(state.address!!)) },
                        )
                        Text(stringResource(Res.string.writing_screen_pin), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(state.pin.orEmpty(), style = MaterialTheme.typography.displaySmall.copy(fontFamily = FontFamily.Monospace, letterSpacing = 6.sp))
                        Text(
                            stringResource(Res.string.writing_screen_transfer_keep_open),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    state.running -> Text(stringResource(Res.string.writing_screen_transfer_no_address, state.pin.toString()))
                    else -> Text(
                        state.note?.text() ?: stringResource(Res.string.writing_screen_off),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.writing_screen_done)) } },
    )
}

/** Colours Fountain elements and lays them out as a script page; only how it's shown, the text itself is unchanged. */
private class FountainHighlight(
    private val heading: Color,
    private val character: Color,
    private val muted: Color,
    /** Where the others writing in a shared script are. */
    private val cursors: List<Int> = emptyList(),
    private val cursorColor: Color = muted,
    /** Who wrote what ("who wrote this"), or null. */
    private val writers: dev.nitrate.core.writing.story.Attribution? = null,
    /** Misspelt words (ranges of the text with its markers), underlined. */
    private val misspelled: List<IntRange> = emptyList(),
    private val misspeltColor: Color = muted,
    /** How many characters fit across, for laying the script out as a page (core `ScriptPage`); 0 before it's measured. */
    private val columns: Int = 0,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        // Scene ids are hidden: the editor shows the script without them.
        val hidden = dev.nitrate.core.writing.story.Outline.Hidden(text.text)
        val shown = hidden.shown
        val elements = Fountain.classify(shown)
        val page = ScriptPage(shown, elements, columns)
        val styled = buildAnnotatedString {
            append(page.shown)
            fun style(s: SpanStyle, from: Int, to: Int) = addStyle(s, page.toShown(from), page.endShown(to))
            writers?.takeIf { it.length == text.text.length }?.let { w ->
                var at = 0
                for (r in w.runs()) {
                    val a = hidden.toShown(at)
                    val b = hidden.toShown(at + r.length)
                    if (a < b) style(SpanStyle(background = Color(dev.nitrate.core.writing.story.StoryColors.writer(r.userId)).copy(alpha = 0.22f)), a, b)
                    at += r.length
                }
            }
            var offset = 0
            for ((i, line) in shown.split('\n').withIndex()) {
                val style = when (elements.getOrNull(i)) {
                    Element.SCENE_HEADING -> SpanStyle(color = heading, fontWeight = FontWeight.Bold)
                    Element.CHARACTER -> SpanStyle(color = character, fontWeight = FontWeight.Bold)
                    Element.PARENTHETICAL -> SpanStyle(color = muted, fontStyle = FontStyle.Italic)
                    Element.TRANSITION -> SpanStyle(color = heading)
                    Element.NOTE, Element.BONEYARD, Element.SYNOPSIS -> SpanStyle(color = muted, fontStyle = FontStyle.Italic)
                    Element.SECTION, Element.TITLE_PAGE -> SpanStyle(color = muted, fontWeight = FontWeight.Bold)
                    else -> null
                }
                if (style != null && line.isNotEmpty()) style(style, offset, offset + line.length)
                if (elements.getOrNull(i) != Element.NOTE && elements.getOrNull(i) != Element.BONEYARD) {
                    for (e in Fountain.emphasis(line)) {
                        style(
                            SpanStyle(
                                fontWeight = if (e.bold) FontWeight.Bold else null,
                                fontStyle = if (e.italic) FontStyle.Italic else null,
                                textDecoration = if (e.underline) TextDecoration.Underline else null,
                            ),
                            offset + e.start, offset + e.end,
                        )
                    }
                }
                offset += line.length + 1
            }
            for (r in misspelled) {
                if (r.last >= text.text.length) continue
                val a = hidden.toShown(r.first)
                val b = hidden.toShown(r.last + 1)
                if (a < b) style(SpanStyle(textDecoration = TextDecoration.Underline, background = misspeltColor.copy(alpha = 0.16f)), a, b)
            }
            // Others' cursors: the character they're at is marked (the one before, at the end of a line).
            for (original in cursors) {
                val c = hidden.toShown(original)
                val at = if (c < shown.length && shown[c] != '\n') c else c - 1
                if (at in shown.indices) style(SpanStyle(background = cursorColor), at, at + 1)
            }
        }
        return TransformedText(styled, object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = page.toShown(hidden.toShown(offset))
            override fun transformedToOriginal(offset: Int) = hidden.toOriginal(page.toScript(offset))
        })
    }
}

/** How long "Sent to Fade In" stays. */
private const val SENT_NOTE_MS = 6_000L
