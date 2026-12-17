package ly.anoma.hex

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import ly.anoma.hex.speech.ModelChoice
import ly.anoma.hex.speech.ModelChoiceStore
import ly.anoma.hex.speech.ModelStore
import ly.anoma.hex.speech.ModelStore.Problem
import ly.anoma.hex.speech.ModelStore.State
import ly.anoma.hex.speech.SpeechModel
import ly.anoma.hex.speech.SpeechPreferences
import ly.anoma.hex.speech.packTestSamples
import ly.anoma.hex.speech.systemLocales
import ly.anoma.hex.typing.TypingPreferences

internal object LocalDocument : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

private data class Compared(val name: Int, val bytes: Long, val measurement: SpeechModel.PackCheck?)

private class ModelWork(
    val busy: Boolean = false,
    val problem: Problem? = null,
    val failed: Boolean = false,
    val note: String? = null,
    val transfer: PackTransfer? = null,
    val progress: Int = -1,
    val results: List<Compared> = emptyList(),
)

private val modelWork = MutableStateFlow(ModelWork())

private fun runModelWork(run: () -> ModelWork) {
    val current = modelWork.value
    if (current.busy || !modelWork.compareAndSet(current, ModelWork(busy = true))) return
    thread(name = "Kern packs") {
        modelWork.value = try {
            run()
        } catch (_: Exception) {
            ModelWork(problem = Problem.Storage)
        } catch (_: OutOfMemoryError) {
            ModelWork(problem = Problem.Check)
        }
    }
}

private fun mb(bytes: Long) = "%.1f MB".format(bytes / 1_000_000.0)

private fun download(app: Context, selected: List<Pack>) {
    val batch = PackTransfer()
    runModelWork {
        var count = 0
        for (pack in selected) {
            if (batch.cancelled) break
            fun progress(percent: Int) {
                val status = if (percent == 100) "Verifying" else "Downloading"
                modelWork.value = ModelWork(true, transfer = batch, progress = percent,
                    note = "$status ${pack.title} · ${count + 1} of ${selected.size}")
            }
            progress(0)
            val error = try {
                batch.download(app, pack, ::progress)
            } catch (_: Exception) {
                Problem.Storage
            }
            if (error != null) {
                if (batch.cancelled) break
                val reason = if (error == Problem.Storage || error == Problem.LocalFile)
                    "Check Network access, your connection and free space." else app.getString(error.message)
                return@runModelWork ModelWork(failed = true, note = "${pack.title} failed. $reason")
            }
            count++
        }
        val status = if (batch.cancelled && count < selected.size) "Canceled" else "Finished"
        ModelWork(note = "$status · $count of ${selected.size} installed. Network access can be turned off now.")
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable private fun PackRow(
    pack: Pack, shapes: ListItemShapes, recommended: Boolean, selected: Boolean,
    stored: Long, enabled: Boolean, busy: Boolean, manage: () -> Unit, choose: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val icons = LocalIcons.current
    val installed = stored > 0
    val checked = if (installed) enabled else selected
    val icon = when {
        pack.voice != null -> icons.mic
        pack.dictionary == null -> icons.stars
        else -> null
    }
    SegmentedListItem(
        checked = checked, onCheckedChange = choose, enabled = !busy, shapes = shapes,
        colors = ListItemDefaults.segmentedColors(
            containerColor = colors.surfaceContainer,
            selectedContainerColor = if (installed) colors.surfaceContainer else colors.primaryContainer,
        ),
        leadingContent = {
            Surface(modifier = Modifier.size(44.dp).clearAndSetSemantics {},
                color = when {
                    selected -> colors.primary
                    icon != null -> colors.tertiaryContainer
                    else -> colors.surfaceContainerHighest
                }, shape = when {
                    selected -> MaterialShapes.Cookie12Sided.toShape()
                    icon != null -> MaterialShapes.Clover8Leaf.toShape()
                    else -> CircleShape
                }) {
                Box(contentAlignment = Alignment.Center) {
                    when {
                        selected -> Icon(painterResource(icons.check), null, Modifier.size(24.dp))
                        icon != null -> Icon(painterResource(icon), null, Modifier.size(24.dp))
                        else -> Text(pack.dictionary!!.code.uppercase(), style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold, maxLines = 1, fontSize = 14.sp)
                    }
                }
            }
        },
        trailingContent = {
            if (installed) {
                IconButton(onClick = manage, enabled = !busy) {
                    Icon(painterResource(icons.more), "Manage ${pack.title}")
                }
            } else Text(mb(pack.bytes), style = MaterialTheme.typography.labelLarge)
        },
        supportingContent = {
            Text(if (installed) "${if (enabled) "On" else "Off"} · ${mb(stored)}" else pack.detail)
        },
        overlineContent = if (!recommended || installed) null else ({
            Surface(shape = CircleShape, color = colors.tertiary, modifier = Modifier.padding(bottom = 4.dp)) {
                Text("Recommended", Modifier.padding(horizontal = 9.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelMedium)
            }
        }),
    ) { Text(pack.title, fontWeight = FontWeight.SemiBold) }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable private fun PackFilters(filter: Int, change: (Int) -> Unit) {
    val labels = listOf("All", "Available", "Installed")
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        labels.forEachIndexed { i, name ->
            ToggleButton(checked = filter == i, onCheckedChange = { change(i) },
                shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    labels.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                }, contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)) {
                if (filter == i) {
                    Icon(painterResource(LocalIcons.current.check), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(name)
            }
        }
    }
}
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable internal fun OfflineModels(back: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext
    val work by modelWork.collectAsState()
    // A fast toggle can finish between frames. Use the completed operation as the cache key.
    val refresh = work.takeUnless { it.busy }
    val stored = remember(refresh) { packs.associateWith { it.stored(app) } }
    val installed = stored.filterValues { it > 0 }.keys
    var revision by remember { mutableIntStateOf(0) }
    DisposableEffect(app) {
        val prefs = app.getSharedPreferences("speech", Context.MODE_PRIVATE)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> revision++ }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val active = remember(refresh, revision) { installed.associateWith { it.enabled(app) } }
    val languages = remember {
        val layout = TypingPreferences(app).layout ?: SpeechPreferences(app).spoken.layout
        systemLocales(app).map { if (it.language == "no") "nb" else it.language }.toSet() + layout?.layoutCode
    }
    var choices by rememberSaveable { mutableStateOf(listOf<String>()) }
    val selected = packs.filter { it.name in choices && it !in installed }
    val total = mb(selected.sumOf { it.bytes })
    var review by remember { mutableStateOf(false) }
    var managing by remember { mutableStateOf<Pack?>(null) }
    var deleting by remember { mutableStateOf<Pack?>(null) }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var importing by rememberSaveable { mutableStateOf<String?>(null) }
    val importFile = rememberLauncherForActivityResult(LocalDocument) { uri ->
        val pack = packs.find { it.name == importing }
        importing = null
        if (uri != null && pack != null) runModelWork {
            val problem = when {
                uri.scheme != "content" || uri.authority !in setOf("com.android.externalstorage.documents",
                    "com.android.providers.downloads.documents") -> Problem.LocalFile
                else -> pack.install(app) { app.contentResolver.openInputStream(uri) }
            }
            ModelWork(problem = problem, note = if (problem == null) "${pack.title} installed" else null)
        }
    }
    fun settings() {
        try {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.packageName}")))
        } catch (_: ActivityNotFoundException) {
            modelWork.value = ModelWork(note = "Open Android Settings → Apps → Kern.")
        }
    }
    LaunchedEffect(installed) { choices = choices.filterNot { name -> installed.any { it.name == name } } }

    Column(Modifier.widthIn(max = 520.dp).fillMaxSize()) {
        val scroll = rememberScrollState()
        Column(Modifier.weight(1f).verticalScroll(scroll).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SettingsBackButton(back)
                Text(PACKS, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold)
            }
            val colors = MaterialTheme.colorScheme
            Surface(shape = RoundedCornerShape(28.dp), color = colors.primaryContainer) {
                Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Surface(color = colors.primary, shape = MaterialShapes.Cookie12Sided.toShape()) {
                        Icon(painterResource(LocalIcons.current.packs), null, Modifier.padding(15.dp).size(32.dp))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(if (installed.isEmpty()) "Ready offline" else "${mb(stored.values.sum())} on device",
                            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(if (installed.isEmpty()) "English typing and Polish suggestions included." else
                            "Tap an installed pack to turn it on or off.", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            PackFilters(filter) { filter = it }
            if (filter == 2 && installed.isEmpty()) Label("No optional packs installed.", lines = Int.MAX_VALUE)
            for ((group, items) in packs.groupBy {
                when { it.dictionary != null -> "Typing dictionaries"; it.voice != null -> "Dictation"; else -> "Writing tools" }
            }) {
                val visible = items.filter { filter == 0 || (it in installed) == (filter == 2) }
                if (visible.isEmpty()) continue
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(group, Modifier.padding(start = 12.dp, bottom = 8.dp).semantics { heading() },
                        style = MaterialTheme.typography.titleMedium, color = colors.primary, fontWeight = FontWeight.Bold)
                    visible.forEachIndexed { index, pack ->
                        val recommended = pack.voice == ModelStore.tiny ||
                            (pack.dictionary != null && pack.dictionary.code in languages)
                        val on = active[pack] == true
                        PackRow(pack, ListItemDefaults.segmentedShapes(index, visible.size), recommended,
                            pack in selected, stored.getValue(pack), on, work.busy, { managing = pack }) { checked ->
                            if (pack in installed) runModelWork { ModelWork(problem = pack.change(app, checked)) }
                            else choices = if (checked) choices + pack.name else choices - pack.name
                        }
                    }
                }
            }
            if (installed.any { it.voice != null } && filter != 1) SpeechSettings(revision)
            Card {
                Entry("App permissions", "On GrapheneOS, turn Network off here after downloading.", "↗", { settings() })
            }
        }
        val message = work.problem?.let { stringResource(it.message) } ?: work.note
        if (work.busy || message != null || selected.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val colors = MaterialTheme.colorScheme
                if (message != null) {
                    val error = work.problem != null || work.failed
                    Surface(color = if (error) colors.errorContainer else colors.secondaryContainer,
                        shape = RoundedCornerShape(24.dp)) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                style = MaterialTheme.typography.bodyMedium)
                            if (!work.busy) Row {
                                TextButton(onClick = { settings() }) { Text("App settings") }
                                TextButton(onClick = { modelWork.value = ModelWork() }) { Text("Dismiss") }
                            }
                        }
                    }
                }
                if (work.busy) {
                    if (work.progress in 0..99) LinearWavyProgressIndicator(progress = { work.progress / 100f },
                        modifier = Modifier.fillMaxWidth(), waveSpeed = 0.dp)
                    else LinearProgressIndicator(Modifier.fillMaxWidth())
                    work.transfer?.let { transfer ->
                        TextButton(onClick = { transfer.cancel() }) { Text("Cancel download") }
                    }
                } else if (selected.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalIconButton(onClick = { choices = emptyList() }, modifier = Modifier.size(56.dp)) {
                            Icon(painterResource(LocalIcons.current.cancel), "Clear selection")
                        }
                        Button(onClick = { review = true }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
                            Icon(painterResource(LocalIcons.current.download), null, Modifier.size(24.dp))
                            Spacer(Modifier.width(10.dp))
                            Text("Review ${selected.size} · $total", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
        }
    }
    managing?.let { pack ->
        ModalBottomSheet(onDismissRequest = { managing = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)
                .padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(pack.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("${pack.detail} · ${mb(stored.getValue(pack))} stored")
                Toggle("Use this pack", null, active[pack] == true, !work.busy) { enabled ->
                    runModelWork { ModelWork(problem = pack.change(app, enabled)) }
                }
                OutlinedButton(onClick = { managing = null; deleting = pack }, modifier = Modifier.fillMaxWidth(),
                    enabled = !work.busy) { Text("Remove pack", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
    if (review && selected.isNotEmpty() && !work.busy) {
        ModalBottomSheet(onDismissRequest = { review = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.widthIn(max = 520.dp).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)
                .padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialShapes.Cookie12Sided.toShape()) {
                    Icon(painterResource(LocalIcons.current.download), null, Modifier.padding(14.dp).size(30.dp))
                }
                Text("Download $total?", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                selected.forEach { pack ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(pack.title, Modifier.weight(1f))
                        Text(mb(pack.bytes))
                    }
                }
                Text("GitHub sees your IP address and file names. Mobile data may apply. Kern verifies each file before enabling it.")
                Text("Android grants internet access to the whole app. Only this batch is approved. On GrapheneOS, turn Network off manually afterward.",
                    style = MaterialTheme.typography.bodyMedium)
                Button(onClick = {
                    review = false
                    download(app, selected)
                }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Download once") }
                if (selected.size == 1) OutlinedButton(onClick = {
                    review = false
                    importing = selected.single().name
                    try { importFile.launch(arrayOf("*/*")) }
                    catch (_: ActivityNotFoundException) { modelWork.value = ModelWork(problem = Problem.LocalFile) }
                }, modifier = Modifier.fillMaxWidth()) { Text("Import ${selected.single().name} offline") }
                TextButton(onClick = { review = false }, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
            }
        }
    }
    deleting?.let { pack ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Remove ${pack.title}?") },
            text = { Text("Frees ${mb(stored.getValue(pack))}. You can install it again later.") },
            confirmButton = { TextButton(onClick = {
                deleting = null
                runModelWork { ModelWork(problem = pack.change(app, false, remove = true)) }
            }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } })
    }
}

@Composable private fun SpeechSettings(revision: Int) {
    val app = LocalContext.current.applicationContext
    val speech = remember(app) { SpeechPreferences(app) }
    val choice = remember(app) { ModelChoiceStore(app) }
    val english by ModelStore.english.state.collectAsState()
    val work by modelWork.collectAsState()
    val auto = remember(revision) { speech.pickModel }
    val waitingForParakeet = remember(revision, english, work) {
        auto && choice.state.decided && !speech.fastEnglishOffByHand && english != State.Ready
    }
    LaunchedEffect(app) { choice.opened() }
    Label("Dictation options", weight = FontWeight.SemiBold)
    Card {
        Toggle(stringResource(R.string.offline_models_auto),
            stringResource(if (waitingForParakeet) R.string.offline_models_import_english else R.string.offline_models_auto_detail),
            on = auto, enabled = !work.busy, noteLines = 3) {
            speech.pickModel = it
            speech.fastEnglishOffByHand = ModelChoice.offByHandWhenLabTurned(it, speech.fastEnglishOffByHand)
            if (it) choice.opened() else choice.clear()
        }
    }
    Card {
        val compareAction: (() -> Unit)? = if (work.busy) null else ({ runModelWork { compareModels(app) } })
        Entry(stringResource(R.string.offline_models_compare),
            stringResource(R.string.offline_models_compare_detail), noteLines = 4, action = compareAction)
        for ((name, bytes, result) in work.results) {
            Rule()
            val note = when {
                result == null -> stringResource(R.string.offline_models_check_failed)
                else -> stringResource(R.string.offline_models_result, result.wallMs, result.processPssKiB / 1024, modelMb(bytes),
                    stringResource(if (result.phraseMatched) R.string.offline_models_matched else R.string.offline_models_mismatch))
            }
            Entry(stringResource(name), note, noteLines = 3)
        }
    }
}

private fun compareModels(app: Context): ModelWork {
    val pcm = packTestSamples(app) ?: return ModelWork(problem = Problem.Check)
    val results = buildList {
        for ((store, title) in listOf(ModelStore.tiny to R.string.offline_models_bundled,
            ModelStore.small to R.string.offline_models_small, ModelStore.english to R.string.offline_models_parakeet)) {
            val installed = store.installed(app) ?: continue
            val bytes = installed.length()
            val file = store.verified(app)
            add(Compared(title, bytes, file?.let { SpeechModel.checkPack(app, it, store == ModelStore.english, pcm) }))
        }
    }
    return ModelWork(results = results)
}

private fun modelMb(bytes: Long) = (bytes + 500_000) / 1_000_000

private val Problem.message get() = when (this) {
    Problem.LocalFile -> R.string.offline_models_local_file_error
    Problem.Format, Problem.Size, Problem.Digest -> R.string.offline_models_wrong_file
    Problem.Space -> R.string.offline_models_low_space
    Problem.Check -> R.string.offline_models_check_failed
    Problem.Storage -> R.string.offline_models_storage_error
    Problem.Busy -> R.string.offline_models_working
}
