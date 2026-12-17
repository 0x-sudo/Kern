package ly.anoma.hex

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.flow.MutableStateFlow
import ly.anoma.hex.speech.ModelChoice
import ly.anoma.hex.speech.ModelChoiceStore
import ly.anoma.hex.speech.ModelStore
import ly.anoma.hex.speech.ModelStore.Problem
import ly.anoma.hex.speech.ModelStore.State
import ly.anoma.hex.speech.SpeechModel
import ly.anoma.hex.speech.SpeechPreferences
import ly.anoma.hex.speech.packTestSamples
import kotlin.concurrent.thread

private object LocalModelDocument : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

private data class Compared(val name: Int, val bytes: Long, val measurement: SpeechModel.PackCheck?)

private data class ModelWork(
    val busy: Boolean = false,
    val problem: Problem? = null,
    val results: List<Compared> = emptyList(),
)

private val modelWork = MutableStateFlow(ModelWork())

private fun runModelWork(run: () -> ModelWork) {
    val current = modelWork.value
    if (current.busy || !modelWork.compareAndSet(current, ModelWork(busy = true))) return
    thread(name = "Hex offline models") {
        modelWork.value = try {
            run()
        } catch (_: Exception) {
            ModelWork(problem = Problem.Storage)
        } catch (_: OutOfMemoryError) {
            ModelWork(problem = Problem.Check)
        }
    }
}

@Composable internal fun OfflineModels() {
    val app = LocalContext.current.applicationContext
    val speech = remember(app) { SpeechPreferences(app) }
    val choice = remember(app) { ModelChoiceStore(app) }
    val english by ModelStore.english.state.collectAsState()
    val work by modelWork.collectAsState()
    var settingsRevision by remember { mutableIntStateOf(0) }
    val fast = remember(settingsRevision) { speech.fastEnglish }
    val auto = remember(settingsRevision) { speech.pickModel }
    val waitingForParakeet = remember(settingsRevision, english, work) {
        auto && choice.state.decided && !speech.fastEnglishOffByHand && english != State.Ready
    }
    DisposableEffect(app) {
        val prefs = app.getSharedPreferences("speech", Context.MODE_PRIVATE)
        val choices = app.getSharedPreferences(ModelChoiceStore.FILE, Context.MODE_PRIVATE)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> settingsRevision++ }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        choices.registerOnSharedPreferenceChangeListener(listener)
        onDispose {
            prefs.unregisterOnSharedPreferenceChangeListener(listener)
            choices.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }
    LaunchedEffect(app) {
        ModelStore.small.refresh(app)
        ModelStore.english.refresh(app)
        choice.opened()
    }
    Label(stringResource(R.string.offline_models_title))
    Card {
        Entry(stringResource(R.string.offline_models_bundled),
            stringResource(R.string.offline_models_bundled_detail), noteLines = 3)
        for (store in listOf(ModelStore.small, ModelStore.english)) {
            Rule()
            ModelPackRows(app, store, work)
        }
    }
    Card {
        Toggle(stringResource(R.string.offline_models_fast),
            stringResource(if (english == State.Ready) R.string.offline_models_fast_detail else R.string.offline_models_import_english),
            on = fast && english == State.Ready, enabled = english == State.Ready && !work.busy, noteLines = 3) {
            speech.fastEnglishOffByHand = ModelChoice.offByHandWhenFasterEnglishTurned(it, speech.fastEnglishOffByHand)
            speech.fastEnglish = it
        }
        Rule()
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
    if (work.busy) Label(stringResource(R.string.offline_models_working))
    work.problem?.let { Label(stringResource(it.message), lines = Int.MAX_VALUE) }
}

@Composable private fun ModelPackRows(app: Context, store: ModelStore, work: ModelWork) {
    val status by store.state.collectAsState()
    val faster = store == ModelStore.english
    val title = if (faster) R.string.offline_models_parakeet else R.string.offline_models_small
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(LocalModelDocument) { uri ->
        if (uri != null) runModelWork {
            val problem = store.importFrom(app, uri)
            if (problem == null && faster) ModelChoiceStore(app).opened()
            ModelWork(problem = problem)
        }
    }
    val stored = remember(status, work) { store.storageBytes(app) }
    val detail = if (stored == 0L) stringResource(R.string.offline_models_source, store.sourceName, store.megabytes)
        else stringResource(R.string.offline_models_stored, modelMb(stored))
    val statusLabel = stringResource(when (status) {
        State.Available -> R.string.offline_models_missing
        State.Inactive -> R.string.offline_models_inactive
        State.Ready -> R.string.offline_models_ready
    })
    Entry(stringResource(title), "$statusLabel · $detail", noteLines = 3)
    if (work.busy) return
    val choose = {
        try {
            picker.launch(arrayOf("*/*"))
        } catch (_: ActivityNotFoundException) {
            modelWork.value = ModelWork(problem = Problem.LocalFile)
        }
    }
    when (status) {
        State.Available -> Entry(stringResource(R.string.offline_models_import),
            stringResource(R.string.offline_models_import_detail), action = choose, noteLines = 3)
        State.Inactive -> Entry(stringResource(R.string.offline_models_restore), action = {
            runModelWork { ModelWork(problem = store.restore(app)) }
        })
        State.Ready -> Entry(stringResource(if (faster) R.string.offline_models_revert_english else R.string.offline_models_revert_small),
            action = {
                runModelWork {
                    val problem = store.rollback(app)
                    if (problem == null) SpeechModel.releaseSoon()
                    ModelWork(problem = problem)
                }
            })
    }
    if (stored > 0) {
        if (!confirmDelete) {
            Entry(stringResource(R.string.offline_models_delete), action = { confirmDelete = true })
        } else {
            Entry(stringResource(R.string.offline_models_delete_confirm), value = stringResource(R.string.offline_models_delete),
                action = {
                    confirmDelete = false
                    runModelWork {
                        val problem = store.delete(app)
                        if (problem == null) {
                            if (faster) SpeechPreferences(app).apply {
                                fastEnglishOffByHand = true
                                fastEnglish = false
                            }
                            SpeechModel.releaseSoon()
                        }
                        ModelWork(problem = problem)
                    }
                })
            Entry(stringResource(R.string.learn_fixes_cancel), action = { confirmDelete = false })
        }
    }
}

private fun compareModels(app: Context): ModelWork {
    val pcm = packTestSamples(app) ?: return ModelWork(problem = Problem.Check)
    val results = buildList {
        val bundledBytes = app.assets.openFd("whisper-tiny.bin").use { it.length }
        add(Compared(R.string.offline_models_bundled, bundledBytes, SpeechModel.checkPack(app, null, false, pcm)))
        for ((store, title) in listOf(ModelStore.small to R.string.offline_models_small, ModelStore.english to R.string.offline_models_parakeet)) {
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