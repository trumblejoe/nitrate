package dev.nitrate.tv.plugins.writing

import dev.nitrate.android.words.string
import dev.nitrate.android.words.said
import dev.nitrate.android.words.text
import androidx.compose.ui.res.stringResource
import dev.nitrate.android.writing.asTransferDocs
import dev.nitrate.android.writing.RevisionPrint
import dev.nitrate.android.writing.ScriptExports
import dev.nitrate.core.writing.story.revision
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import dev.nitrate.android.writing.WritingStore
import dev.nitrate.core.plugins.PlaybackControls
import dev.nitrate.core.writing.Element
import dev.nitrate.core.writing.ExportFormat
import dev.nitrate.core.writing.Fountain
import dev.nitrate.core.writing.Scripts
import dev.nitrate.core.writing.TransferServer
import dev.nitrate.android.writing.lanAddress
import dev.nitrate.core.writing.WritingDoc
import dev.nitrate.tv.R
import kotlinx.coroutines.delay
import androidx.compose.runtime.produceState
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private enum class Mode { EDIT, DOCUMENTS, HELP, SHARE, SCENES, LISTS, MAP, DRAFTS, REPORTS, ACTIVITY, TABLE_READ }

private val ELEMENT_KEYS = mapOf(
    Key.One to Element.SCENE_HEADING,
    Key.Two to Element.ACTION,
    Key.Three to Element.CHARACTER,
    Key.Four to Element.PARENTHETICAL,
    Key.Five to Element.DIALOGUE,
    Key.Six to Element.TRANSITION,
)

private const val AUTOSAVE_MS = 800L
private const val BACKUP_MS = 5_000L
private const val RETRY_MS = 60_000L

/**
 * A keyboard-first Fountain editor. Used beside the video in the player ([playback] set) and
 * as a full-screen page. Saves as you type; [backup] also keeps a copy on the Jellyfin server.
 */
@Composable
fun WritingEditor(
    store: WritingStore,
    backup: Boolean,
    playback: PlaybackControls?,
    modifier: Modifier = Modifier,
    /** Shared screenplays (Companion plugin), when the app has them; also each script's story. */
    shared: dev.nitrate.android.writing.SharedWriting? = null,
    /** This user's name, on their comments and changes. */
    selfName: String? = null,
    /** Suggestions while typing, Enter leaving the blank lines, Tab changing the line (core `ScriptAssist`). */
    typingHelp: Boolean = true,
    /** The daily writing goal ([goalUnit]s; 0 for none) and how to change it. */
    goal: Int = 0,
    goalUnit: dev.nitrate.core.writing.GoalUnit = dev.nitrate.core.writing.GoalUnit.WORDS,
    onSetGoal: (Int, dev.nitrate.core.writing.GoalUnit) -> Unit = { _, _ -> },
    /** The writing settings, for how exports print (paper, scene numbers, CONT'D). */
    settings: dev.nitrate.core.writing.WritingSettings = dev.nitrate.core.writing.WritingSettings(),
    /** The device's voices for table reads (null: none), and this user's id for reading together. */
    speech: dev.nitrate.android.writing.Speech? = null,
    userId: String? = null,
) {
    val docs by store.docs.collectAsState()
    var docId by remember { mutableStateOf<String?>(null) }
    var value by remember { mutableStateOf(TextFieldValue("")) }
    var loaded by remember { mutableStateOf(false) }
    // Last text written to disk, so opening a document doesn't count as an edit.
    var savedText by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(Mode.EDIT) }
    var status by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val editorFocus = remember { FocusRequester() }
    // Find and replace above the script; the editor keeps what's looked for, for F3 and Enter on a match.
    var finding by remember { mutableStateOf(false) }
    val find = remember { TvFindState() }
    val context = LocalContext.current

    // Open the most recent document, after sending anything written offline and pulling in
    // anything newer from the server.
    LaunchedEffect(Unit) {
        if (backup) {
            store.flushPending()
            store.restore().takeIf { it > 0 }?.let { status = context.getString(R.string.writing_editor_restored, it) }
        }
        val id = store.docs.value.firstOrNull()?.id ?: store.create()
        docId = id
        savedText = store.read(id)
        value = TextFieldValue(savedText)
        loaded = true
        runCatching { editorFocus.requestFocus() }
    }

    fun open(id: String) {
        scope.launch {
            docId = id
            savedText = store.read(id)
            value = TextFieldValue(savedText)
            mode = Mode.EDIT
            runCatching { editorFocus.requestFocus() }
        }
    }

    // A shared script (Companion plugin): everyone's changes merge as they type.
    val sharedOn by (shared?.available ?: kotlinx.coroutines.flow.flowOf(false)).collectAsState(false)
    val linkedId = docs.firstOrNull { it.id == docId }?.sharedId
    val session = remember(docId, linkedId, sharedOn) { docId?.takeIf { linkedId != null && sharedOn }?.let { shared?.session(it, scope) } }
    // The table read (and reading together, in a shared script): the voice starts only when it's opened.
    val reader = remember(docId, session) {
        dev.nitrate.android.writing.TableReader(speech, scope, session?.let { s -> userId?.let { dev.nitrate.android.writing.SessionReadingLink(s, it, scope) } })
    }
    DisposableEffect(reader) { onDispose { reader.close() } }
    LaunchedEffect(reader, value.text) { reader.setScript(value.text) }
    val readerState by reader.state.collectAsState()
    DisposableEffect(session) {
        session?.start()
        onDispose { session?.close() }
    }
    val others by (session?.others ?: kotlinx.coroutines.flow.MutableStateFlow(emptyList())).collectAsState()
    val sessionStatus by (session?.status ?: kotlinx.coroutines.flow.MutableStateFlow(null)).collectAsState()
    val sessionPending by (session?.pending ?: kotlinx.coroutines.flow.MutableStateFlow(false)).collectAsState()
    LaunchedEffect(session) {
        val s = session ?: return@LaunchedEffect
        if (value.text != s.text.value) value = TextFieldValue(s.text.value, TextRange(s.text.value.length))
        s.remote.collect { change ->
            val t = s.text.value
            val sel = value.selection
            value = TextFieldValue(t, TextRange(change.op.transformIndex(sel.start).coerceIn(0, t.length), change.op.transformIndex(sel.end).coerceIn(0, t.length)))
        }
    }
    LaunchedEffect(sessionStatus) {
        if (sessionStatus == dev.nitrate.core.writing.SharedScriptSession.Status.UNAVAILABLE) {
            docId?.let { shared?.lost(it) }
            status = context.getString(R.string.writing_editor_unshared)
        }
    }
    /**
     * Every change to the text goes through here, so a shared script hears of it. With typing
     * help, Enter alone leaves the blank lines a screenplay needs (core `ScriptAssist`).
     */
    // What the writer types counts towards the daily goal (not others' changes, moves or restores).
    var typedToday by remember { mutableStateOf(dev.nitrate.core.writing.Written.NONE) }
    fun change(v: TextFieldValue, typed: Boolean = false) {
        val old = value
        val smart = if (typingHelp && v.selection.collapsed) {
            dev.nitrate.core.writing.ScriptAssist.enterTyped(old.text, old.selection.start, !old.selection.collapsed, v.text, v.selection.start)
        } else null
        val next = smart?.let { TextFieldValue(it.text, TextRange(it.caret)) } ?: v
        if (typed && next.text != old.text) typedToday += dev.nitrate.core.writing.WritingGoals.measure(old.text, next.text)
        value = next
        session?.edit(next.text, next.selection.start)
    }

    fun applyTyped(edit: dev.nitrate.core.writing.TypedEdit) = change(TextFieldValue(edit.text, TextRange(edit.caret)), typed = true)

    fun today() = System.currentTimeMillis().let { dev.nitrate.core.writing.WritingGoals.dayOf(it + java.util.TimeZone.getDefault().getOffset(it)) }
    val writtenAll by store.written.collectAsState()
    val todayWritten = (store.writtenDays(writtenAll).lastOrNull { it.day == today() } ?: dev.nitrate.core.writing.WritingDay(today())) + typedToday
    val latestTyped by androidx.compose.runtime.rememberUpdatedState(typedToday)
    DisposableEffect(Unit) { onDispose { latestTyped.takeIf { !it.isEmpty }?.let { store.addWrittenLater(today(), it) } } }

    // Suggestions for the line being typed; Escape puts them away until the text changes.
    var dismissedAt by remember(docId) { mutableStateOf<String?>(null) }
    val completion = remember(value.text, value.selection, typingHelp, dismissedAt) {
        if (!typingHelp || !value.selection.collapsed || dismissedAt == value.text) null
        else dev.nitrate.core.writing.ScriptAssist.complete(value.text, value.selection.start)
    }

    fun applyOp(op: dev.nitrate.core.writing.TextOperation) {
        val sel = value.selection
        val t = op.apply(value.text)
        change(TextFieldValue(t, TextRange(op.transformIndex(sel.start).coerceIn(0, t.length), op.transformIndex(sel.end).coerceIn(0, t.length))))
    }

    // ---- Story: scenes, lists, map, activity ----
    val scriptStory = remember(docId, session) { docId?.let { id -> shared?.storyFor(id, session, scope) } }
    val story by (scriptStory?.story ?: kotlinx.coroutines.flow.MutableStateFlow(dev.nitrate.core.writing.story.Story())).collectAsState()
    val scenes = remember(value.text) { dev.nitrate.core.writing.story.Outline.scenes(value.text) }
    LaunchedEffect(value.text) {
        delay(1_500)
        dev.nitrate.core.writing.story.Outline.addIds(value.text, skipAt = value.selection.start)?.let(::applyOp)
    }
    val people by produceState(emptyList<dev.nitrate.core.writing.UserRef>(), docId, linkedId) {
        this.value = docId?.let { id -> shared?.let { s -> runCatching { s.writers(id, selfName) }.getOrNull() } }.orEmpty()
    }
    val history = remember(docId, linkedId) { docId?.let { id -> shared?.history(id) } }
    val storyCtx = dev.nitrate.android.writing.StoryContext(
        text = value.text, scenes = scenes, story = story, selfId = shared?.userId, selfName = selfName ?: stringResource(R.string.writing_editor_me), people = people,
        changeStory = { scriptStory?.change(it) }, applyText = ::applyOp,
        openInScript = { scene -> mode = Mode.EDIT; value = value.copy(selection = TextRange(scene.start)); runCatching { editorFocus.requestFocus() } },
        history = history,
    )
    var whoWrote by remember(docId) { mutableStateOf(false) }
    var authorship by remember(docId) { mutableStateOf<Pair<String, dev.nitrate.core.writing.story.Attribution>?>(null) }
    LaunchedEffect(whoWrote, docId) {
        while (whoWrote && docId != null) {
            authorship = runCatching { shared?.authorship(docId!!) }.getOrNull()
            delay(15_000)
        }
        if (!whoWrote) authorship = null
    }
    val writers = remember(authorship, value.text) {
        authorship?.let { (base, a) ->
            if (base == value.text) a else runCatching { a.apply(dev.nitrate.core.writing.TextOperation.diff(base, value.text), shared?.userId.orEmpty(), base) }.getOrNull()
        }
    }

    // Autosave shortly after typing stops; back up less often.
    LaunchedEffect(value.text, docId) {
        val id = docId ?: return@LaunchedEffect
        if (!loaded || value.text == savedText) return@LaunchedEffect
        delay(AUTOSAVE_MS)
        typedToday.takeIf { !it.isEmpty }?.let { w -> typedToday = dev.nitrate.core.writing.Written.NONE; store.addWritten(today(), w) }
        store.save(id, value.text)
        savedText = value.text
        status = context.getString(R.string.writing_editor_saved)
        if (backup) {
            delay(BACKUP_MS)
            status = if (store.backUp(id)) context.getString(R.string.writing_editor_saved_backed_up) else context.getString(R.string.writing_editor_saved_backup_waiting)
        }
    }

    // Keep retrying queued backups while the editor is open, e.g. after working offline.
    LaunchedEffect(backup) {
        while (backup) {
            delay(RETRY_MS)
            if (store.pendingCount > 0 && store.flushPending()) status = context.getString(R.string.writing_editor_saved_backed_up)
        }
    }

    // The file being exported, made before the file picker opens (through core's exports, so
    // Nitrate's hidden scene ids never reach it), and written where the picker says.
    var exporting by remember { mutableStateOf<ByteArray?>(null) }
    fun writeTo(uri: Uri?) {
        val bytes = exporting
        exporting = null
        if (uri == null || bytes == null) return
        runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } }
            .onSuccess { status = context.getString(R.string.writing_editor_exported) }.onFailure { status = context.getString(R.string.writing_editor_export_failed, it.message.toString()) }
    }
    val exportFountain = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ExportFormat.FOUNTAIN.mime), ::writeTo)
    val exportFadeIn = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ExportFormat.FADE_IN.mime), ::writeTo)
    val exportPdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ExportFormat.PDF.mime), ::writeTo)
    val exportFinalDraft = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ExportFormat.FINAL_DRAFT.mime), ::writeTo)
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val text = runCatching { context.contentResolver.openInputStream(uri)?.use { Scripts.importText(it.readBytes()) } }.getOrNull()
                if (text != null) open(store.create(text)) else status = context.getString(R.string.writing_editor_could_not_read)
            }
        }
    }
    /** Exports [draft] (as it is, no revision marks) or else the script, its revision marked as [print] says. */
    fun exportNow(format: ExportFormat, draft: String? = null, print: RevisionPrint = RevisionPrint.MARKED) {
        val text = draft ?: value.text
        val name = Scripts.fileName(text, format)
        scope.launch {
            val bytes = ScriptExports.bytes(format, text, settings, if (draft != null) null else story, if (draft != null) RevisionPrint.CLEAN else print)
            exporting = bytes
            try {
                when (format) {
                    ExportFormat.FOUNTAIN -> exportFountain.launch(name)
                    ExportFormat.FADE_IN -> exportFadeIn.launch(name)
                    ExportFormat.PDF -> exportPdf.launch(name)
                    ExportFormat.FINAL_DRAFT -> exportFinalDraft.launch(name)
                }
            } catch (_: ActivityNotFoundException) {
                // Many TVs have no file picker: fall back to the shared Downloads folder.
                exporting = null
                status = exportToDownloads(context, name, format.mime, bytes)
            }
        }
    }
    fun importNow() {
        try {
            import.launch(arrayOf("text/*", "application/octet-stream", "application/zip", "application/xml"))
        } catch (_: ActivityNotFoundException) {
            status = context.getString(R.string.writing_editor_no_file_picker)
        }
    }

    fun convertCurrentLine(element: Element) = applyTyped(dev.nitrate.core.writing.ScriptAssist.convert(value.text, value.selection.start, element))

    // Computer transfer: off unless switched on here, and always off once the editor closes.
    val latestSettings by rememberUpdatedState(settings)
    val transfer = remember(store) { TransferServer(store.asTransferDocs { latestSettings }) { it.string() } }
    DisposableEffect(transfer) { onDispose { transfer.stop() } }
    val transferState by transfer.state.collectAsState()

    val colors = MaterialTheme.colorScheme
    val highlight = remember(colors, others, writers) {
        FountainHighlight(colors.primary, colors.secondary, colors.onSurfaceVariant, others.map { it.cursor }, colors.primary.copy(alpha = 0.55f), writers)
    }

    Column(modifier.background(colors.surface).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.fillMaxWidth()) {
                Text(Scripts.shownTitle(value.text).text(), style = MaterialTheme.typography.titleLarge, maxLines = 1)
                val sharedNote = when {
                    session == null -> ""
                    sessionStatus == dev.nitrate.core.writing.SharedScriptSession.Status.OFFLINE -> stringResource(R.string.writing_editor_note_offline)
                    others.isNotEmpty() -> stringResource(R.string.writing_editor_note_with, others.joinToString { it.userName })
                    sessionPending -> stringResource(R.string.writing_editor_note_sending)
                    else -> docs.firstOrNull { it.id == docId }?.let { " · " + it.placeLabel.text() }.orEmpty()
                }
                val goalNote = if (goal > 0) stringResource(R.string.writing_editor_note_status, tvGoalProgress(todayWritten, goal, goalUnit)) else ""
                Text(
                    stringResource(R.string.writing_editor_counts, Fountain.wordCount(value.text), Fountain.estimatePages(value.text), goalNote + sharedNote, if (status.isNotEmpty()) stringResource(R.string.writing_editor_note_status, status) else ""),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                )
        }
        // The editor's buttons, scrolled sideways as focus moves along them.
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { mode = if (mode == Mode.DOCUMENTS) Mode.EDIT else Mode.DOCUMENTS }) { Text(stringResource(R.string.writing_editor_documents)) }
            // The script's story: one press each, and again (or Back) for the script.
            listOf(
                Mode.SCENES to stringResource(R.string.writing_editor_scenes), Mode.LISTS to stringResource(R.string.writing_editor_lists), Mode.MAP to stringResource(R.string.writing_editor_map),
                Mode.DRAFTS to stringResource(R.string.writing_editor_drafts), Mode.REPORTS to stringResource(R.string.writing_editor_reports),
            ).forEach { (m, label) ->
                OutlinedButton(onClick = { mode = if (mode == m) Mode.EDIT else m }) { Text(if (mode == m) stringResource(R.string.writing_editor_script) else label) }
            }
            if (history != null) {
                OutlinedButton(onClick = { mode = if (mode == Mode.ACTIVITY) Mode.EDIT else Mode.ACTIVITY }) { Text(if (mode == Mode.ACTIVITY) stringResource(R.string.writing_editor_script) else stringResource(R.string.writing_editor_activity)) }
                OutlinedButton(onClick = { whoWrote = !whoWrote }) { Text(if (whoWrote) stringResource(R.string.writing_editor_who_wrote_on) else stringResource(R.string.writing_editor_who_wrote)) }
            }
            if (sharedOn) OutlinedButton(onClick = { mode = if (mode == Mode.SHARE) Mode.EDIT else Mode.SHARE }) { Text(if (linkedId != null) stringResource(R.string.writing_editor_sharing) else stringResource(R.string.writing_editor_share)) }
            OutlinedButton(onClick = { mode = Mode.EDIT; finding = !finding }) { Text(stringResource(R.string.writing_editor_find)) }
            OutlinedButton(onClick = { mode = if (mode == Mode.TABLE_READ) Mode.EDIT else Mode.TABLE_READ }) {
                Text(
                    when {
                        mode == Mode.TABLE_READ -> stringResource(R.string.writing_editor_script)
                        readerState.offers.isNotEmpty() -> stringResource(R.string.writing_editor_table_read_offer, readerState.offers.first().name)
                        else -> stringResource(R.string.writing_editor_table_read)
                    },
                )
            }
            OutlinedButton(onClick = { mode = if (mode == Mode.HELP) Mode.EDIT else Mode.HELP }) { Text(stringResource(R.string.writing_editor_keys)) }
        }

        when (mode) {
            Mode.EDIT -> Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              fun showMatch(r: IntRange) {
                  value = value.copy(selection = TextRange(r.first, r.last + 1))
                  runCatching { editorFocus.requestFocus() }
              }
              if (finding) FindTv(
                  find, value.text, value.selection,
                  onSelect = ::showMatch,
                  onReplace = { t, caret -> change(TextFieldValue(t, TextRange(caret))) },
                  onClose = { finding = false; runCatching { editorFocus.requestFocus() } },
              )
              BasicTextField(
                value = value,
                onValueChange = { change(it, typed = true) },
                visualTransformation = highlight,
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 17.sp, lineHeight = 24.sp, color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(colors.background.copy(alpha = 0.6f), MaterialTheme.shapes.medium)
                    .padding(16.dp)
                    .focusRequester(editorFocus)
                    .onPreviewKeyEvent { event ->
                        // While finding: F3 (Shift+F3 back) goes on, Enter on a found match goes to the next.
                        if (finding && event.type == KeyEventType.KeyDown && !event.isCtrlPressed &&
                            (event.key == Key.F3 || (event.key == Key.Enter && find.onMatch(value.text, value.selection)))
                        ) {
                            find.step(value.text, value.selection, event.isShiftPressed)?.let(::showMatch)
                            return@onPreviewKeyEvent true
                        }
                        if (event.type == KeyEventType.KeyDown && typingHelp && !event.isCtrlPressed) {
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
                        ELEMENT_KEYS[event.key]?.let { convertCurrentLine(it); return@onPreviewKeyEvent true }
                        when (event.key) {
                            Key.S -> { docId?.let { id -> scope.launch { store.save(id, value.text); status = context.getString(R.string.writing_editor_saved) } }; true }
                            Key.N -> { scope.launch { open(store.create()) }; true }
                            Key.O -> { mode = Mode.DOCUMENTS; true }
                            Key.Slash -> { mode = Mode.HELP; true }
                            Key.F, Key.H -> { finding = true; true }
                            Key.K -> { playback?.togglePlay(); playback != null }
                            Key.J -> { playback?.seekBy(-10_000); playback != null }
                            Key.L -> { playback?.seekBy(30_000); playback != null }
                            else -> false
                        }
                    },
              )
              // Suggestions under the script: Tab takes the first, or Down from the last line reaches them.
              completion?.let { c ->
                  Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                      c.options.take(4).forEach { option ->
                          OutlinedButton(onClick = { applyTyped(c.apply(value.text, option)); runCatching { editorFocus.requestFocus() } }) {
                              Text(option.removeSuffix(" - ").trim(), maxLines = 1)
                          }
                      }
                  }
              }
            }
            Mode.DOCUMENTS -> Documents(
                docs = docs,
                current = docId,
                onOpen = ::open,
                onNew = { scope.launch { open(store.create()) } },
                onDelete = { id ->
                    scope.launch {
                        store.delete(id, backup)
                        if (id == docId) open(store.docs.value.firstOrNull()?.id ?: store.create())
                    }
                },
                onMove = { id, to ->
                    scope.launch {
                        runCatching { shared?.move(id, to) }
                            .onSuccess { status = if (to == null) context.getString(R.string.writing_editor_kept_here) else context.getString(R.string.writing_editor_moved); if (to != null && id == docId) open(store.docs.value.firstOrNull()?.id ?: store.create()) }
                            .onFailure { status = context.getString(R.string.writing_editor_failed, it.said().toString()) }
                    }
                },
                moveTargets = { runCatching { shared?.syncOptions() }.getOrNull().orEmpty().filter { it.account.key != shared?.accountKey } },
                onExport = { format, print -> exportNow(format, print = print) },
                revising = story.revision() != null,
                onImport = ::importNow,
                transfer = transferState,
                onTransfer = { on -> if (on) transfer.start(lanAddress(context)) else transfer.stop() },
                modifier = Modifier.weight(1f),
                sharedWithYou = if (shared != null && sharedOn) ({
                    SharedWithYouItems(shared, docs.mapNotNull { it.sharedId }.toSet()) { s ->
                        scope.launch { runCatching { open(shared.open(s.id)) }.onFailure { status = context.getString(R.string.writing_editor_could_not_open, it.said().toString()) } }
                    }
                }) else null,
            )
            Mode.HELP -> Help(playback != null, typingHelp, Modifier.weight(1f))
            Mode.TABLE_READ -> TableReadTv(reader, together = session != null && userId != null, modifier = Modifier.weight(1f))
            Mode.SCENES, Mode.LISTS, Mode.MAP, Mode.DRAFTS, Mode.REPORTS, Mode.ACTIVITY -> StoryTvPanel(
                storyCtx,
                when (mode) {
                    Mode.SCENES -> StoryTvTab.SCENES; Mode.LISTS -> StoryTvTab.LISTS; Mode.MAP -> StoryTvTab.MAP
                    Mode.DRAFTS -> StoryTvTab.DRAFTS; Mode.REPORTS -> StoryTvTab.REPORTS; else -> StoryTvTab.ACTIVITY
                },
                onBack = { mode = Mode.EDIT },
                modifier = Modifier.weight(1f),
                today = today(),
                goal = TvGoal(goal, goalUnit, store.writtenDays(writtenAll).filter { it.day != today() } + todayWritten, today(), onSetGoal),
                onExport = { text, format -> exportNow(format, text) },
            )
            Mode.SHARE -> if (shared != null && docId != null) SharePanel(
                shared, docId!!, onMessage = { status = it }, onDone = { mode = Mode.EDIT; runCatching { editorFocus.requestFocus() } },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Documents(
    docs: List<WritingDoc>,
    current: String?,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    onDelete: (String) -> Unit,
    /** Moves a script to another account's server, or (null) keeps it on this TV only. */
    onMove: (String, String?) -> Unit = { _, _ -> },
    moveTargets: suspend () -> List<dev.nitrate.android.writing.SharedWriting.SyncOption> = { emptyList() },
    onExport: (ExportFormat, RevisionPrint) -> Unit,
    /** A revision is being marked: offer its revised pages, and a PDF without the marks. */
    revising: Boolean = false,
    onImport: () -> Unit,
    transfer: TransferServer.State,
    onTransfer: (Boolean) -> Unit,
    modifier: Modifier,
    sharedWithYou: (@Composable () -> Unit)? = null,
) {
    var confirmDelete by remember { mutableStateOf<String?>(null) }
    var reallyDelete by remember { mutableStateOf(false) }
    val format = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Wraps when the editor shares the screen with a video.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onNew) { Text(stringResource(R.string.writing_editor_new)) }
            OutlinedButton(onClick = { onExport(ExportFormat.PDF, RevisionPrint.MARKED) }) { Text(stringResource(R.string.writing_editor_export_pdf)) }
            if (revising) {
                OutlinedButton(onClick = { onExport(ExportFormat.PDF, RevisionPrint.REVISED_PAGES) }) { Text(stringResource(R.string.writing_editor_export_pdf_revised_pages)) }
                OutlinedButton(onClick = { onExport(ExportFormat.PDF, RevisionPrint.CLEAN) }) { Text(stringResource(R.string.writing_editor_export_pdf_clean)) }
            }
            OutlinedButton(onClick = { onExport(ExportFormat.FINAL_DRAFT, RevisionPrint.MARKED) }) { Text(stringResource(R.string.writing_editor_export_fdx)) }
            OutlinedButton(onClick = { onExport(ExportFormat.FADE_IN, RevisionPrint.MARKED) }) { Text(stringResource(R.string.writing_editor_export_fadein)) }
            OutlinedButton(onClick = { onExport(ExportFormat.FOUNTAIN, RevisionPrint.MARKED) }) { Text(stringResource(R.string.writing_editor_export_fountain)) }
            OutlinedButton(onClick = onImport) { Text(stringResource(R.string.writing_editor_import)) }
        }
        ListItem(
            selected = false,
            onClick = { onTransfer(!transfer.running) },
            headlineContent = { Text(stringResource(R.string.writing_editor_transfer)) },
            supportingContent = {
                Text(
                    when {
                        transfer.running && transfer.address != null ->
                            stringResource(R.string.writing_editor_transfer_on, transfer.address.toString(), transfer.pin.toString())
                        transfer.running -> stringResource(R.string.writing_editor_transfer_no_address, transfer.pin.toString())
                        else -> transfer.note?.text() ?: stringResource(R.string.writing_editor_transfer_off)
                    },
                )
            },
            trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = transfer.running, onCheckedChange = null) },
        )
        val targets by produceState(emptyList<dev.nitrate.android.writing.SharedWriting.SyncOption>(), confirmDelete) { this.value = moveTargets() }
        LazyColumn(Modifier.fillMaxSize()) {
            sharedWithYou?.let { content -> item(key = "shared-with-you") { Column { content() } } }
            items(docs, key = { it.id }) { doc ->
                val confirming = confirmDelete == doc.id
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ListItem(
                        selected = doc.id == current,
                        onClick = { onOpen(doc.id) },
                        onLongClick = { confirmDelete = doc.id },
                        headlineContent = { Text(doc.shownTitle.text()) },
                        supportingContent = { Text(stringResource(R.string.writing_editor_place_when, doc.placeLabel.text(), format.format(Date(doc.modifiedMs)))) },
                        modifier = Modifier.weight(1f),
                    )
                    // The visible way to what holding OK on a document does.
                    OutlinedButton(onClick = { confirmDelete = if (confirming) null else doc.id; reallyDelete = false }) {
                        val optionsFor = stringResource(R.string.writing_editor_options_for, doc.shownTitle.text())
                        Text(stringResource(R.string.writing_editor_options), Modifier.semantics { contentDescription = optionsFor })
                    }
                }
                if (confirming) ListItem(
                    selected = false,
                    onClick = { if (reallyDelete) { onDelete(doc.id); confirmDelete = null; reallyDelete = false } else reallyDelete = true },
                    headlineContent = { Text(if (reallyDelete) stringResource(R.string.writing_editor_delete_confirm, doc.shownTitle.text()) else stringResource(R.string.writing_editor_delete)) },
                    modifier = Modifier.padding(start = 24.dp),
                )
                // Options open: where else it can go (someone else's script stays theirs).
                if (confirming && doc.ownerName == null) {
                    targets.forEach { o ->
                        ListItem(
                            selected = false,
                            onClick = { onMove(doc.id, o.account.key); confirmDelete = null },
                            headlineContent = { Text(stringResource(R.string.writing_editor_move_to, o.account.serverName, o.account.userName)) },
                            supportingContent = if (doc.isShared) { { Text(stringResource(R.string.writing_editor_sharing_stops)) } } else null,
                            modifier = Modifier.padding(start = 24.dp),
                        )
                    }
                    if (doc.sharedId != null) ListItem(
                        selected = false,
                        onClick = { onMove(doc.id, null); confirmDelete = null },
                        headlineContent = { Text(stringResource(R.string.writing_editor_keep_here)) },
                        supportingContent = { Text(stringResource(R.string.writing_editor_removed_from_server)) },
                        modifier = Modifier.padding(start = 24.dp),
                    )
                    ListItem(selected = false, onClick = { confirmDelete = null }, headlineContent = { Text(stringResource(R.string.writing_editor_cancel)) }, modifier = Modifier.padding(start = 24.dp))
                }
            }
        }
    }
}

@Composable
private fun Help(withVideo: Boolean, typingHelp: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val rows = buildList {
        add("Ctrl+1" to context.getString(R.string.writing_editor_key_scene_heading))
        add("Ctrl+2" to context.getString(R.string.writing_editor_key_action))
        add("Ctrl+3" to context.getString(R.string.writing_editor_key_character))
        add("Ctrl+4" to context.getString(R.string.writing_editor_key_parenthetical))
        add("Ctrl+5" to context.getString(R.string.writing_editor_key_dialogue))
        add("Ctrl+6" to context.getString(R.string.writing_editor_key_transition))
        add("Ctrl+S" to context.getString(R.string.writing_editor_key_save))
        add("Ctrl+N" to context.getString(R.string.writing_editor_key_new))
        add("Ctrl+O" to context.getString(R.string.writing_editor_key_documents))
        add("Ctrl+F" to context.getString(R.string.writing_editor_key_find))
        add("F3" to context.getString(R.string.writing_editor_key_find_next))
        add("Ctrl+\u2190\u2191\u2192\u2193" to context.getString(R.string.writing_editor_key_move_card))
        if (typingHelp) {
            add("Enter" to context.getString(R.string.writing_editor_key_enter)) // English on purpose: the key's name as printed on keyboards
            add("Tab" to context.getString(R.string.writing_editor_key_tab)) // English on purpose: the key's name as printed on keyboards
            add("Shift+Tab" to context.getString(R.string.writing_editor_key_shift_tab)) // English on purpose: the key's name as printed on keyboards
            add("Esc" to context.getString(R.string.writing_editor_key_escape)) // English on purpose: the key's name as printed on keyboards
        }
        if (withVideo) {
            add("Ctrl+K" to context.getString(R.string.writing_editor_key_play_pause))
            add("Ctrl+J / Ctrl+L" to context.getString(R.string.writing_editor_key_seek))
            add("Ctrl+E" to context.getString(R.string.writing_editor_key_hide))
        }
    }
    LazyColumn(modifier) {
        item {
            Text(
                stringResource(R.string.writing_editor_help),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(bottom = 10.dp),
            )
        }
        items(rows) { (key, action) ->
            Row(Modifier.padding(vertical = 3.dp)) {
                Text(key, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(0.4f))
                Text(action, modifier = Modifier.weight(0.6f))
            }
        }
    }
}

/** Colours Fountain elements in place; the text itself is unchanged, so offsets map 1:1. */
private class FountainHighlight(
    private val heading: Color,
    private val character: Color,
    private val muted: Color,
    /** Where the others writing in a shared script are. */
    private val cursors: List<Int> = emptyList(),
    private val cursorColor: Color = muted,
    /** Who wrote what ("who wrote this"), or null. */
    private val writers: dev.nitrate.core.writing.story.Attribution? = null,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        // Scene ids are hidden: the editor shows the script without them.
        val hidden = dev.nitrate.core.writing.story.Outline.Hidden(text.text)
        val shown = hidden.shown
        val elements = Fountain.classify(shown)
        val styled = buildAnnotatedString {
            append(shown)
            writers?.takeIf { it.length == text.text.length }?.let { w ->
                var at = 0
                for (r in w.runs()) {
                    val a = hidden.toShown(at)
                    val b = hidden.toShown(at + r.length)
                    if (a < b) addStyle(SpanStyle(background = Color(dev.nitrate.core.writing.story.StoryColors.writer(r.userId)).copy(alpha = 0.25f)), a, b)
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
                if (style != null && line.isNotEmpty()) addStyle(style, offset, offset + line.length)
                if (elements.getOrNull(i) != Element.NOTE && elements.getOrNull(i) != Element.BONEYARD) {
                    for (e in Fountain.emphasis(line)) {
                        addStyle(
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
            // Others' cursors: the character they're at is marked (the one before, at the end of a line).
            for (original in cursors) {
                val c = hidden.toShown(original)
                val at = if (c < shown.length && shown[c] != '\n') c else c - 1
                if (at in shown.indices) addStyle(SpanStyle(background = cursorColor), at, at + 1)
            }
        }
        return TransformedText(styled, object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = hidden.toShown(offset)
            override fun transformedToOriginal(offset: Int) = hidden.toOriginal(offset)
        })
    }
}

/** Writes to Downloads/Nitrate where a file manager or USB connection can reach it. */
private fun exportToDownloads(context: android.content.Context, name: String, mime: String, bytes: ByteArray): String = runCatching {
    if (Build.VERSION.SDK_INT >= 29) {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Nitrate")
        }
        val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error(context.getString(R.string.writing_editor_no_downloads))
        context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
        context.getString(R.string.writing_editor_exported_downloads, name)
    } else {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: error(context.getString(R.string.writing_editor_no_shared_storage))
        java.io.File(dir, name).writeBytes(bytes)
        context.getString(R.string.writing_editor_exported_to, dir.absolutePath, name)
    }
}.getOrElse { context.getString(R.string.writing_editor_export_failed, it.message.toString()) }

