package ly.anoma.hex

import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ly.anoma.hex.diagnostics.DiagnosticsPage
import ly.anoma.hex.keyboard.KeyColor
import ly.anoma.hex.keyboard.ClipboardHistory
import ly.anoma.hex.keyboard.hexClip
import ly.anoma.hex.keyboard.VoiceOnly
import ly.anoma.hex.keyboard.HoldDelay
import ly.anoma.hex.keyboard.HoldSpace
import ly.anoma.hex.keyboard.KeyboardHeight
import ly.anoma.hex.speech.*
import ly.anoma.hex.typing.AdaptiveTouchModel
import ly.anoma.hex.typing.AdaptiveTouchStore
import ly.anoma.hex.typing.TypingPreferences
import ly.anoma.hex.words.ImportedWordsRows
import ly.anoma.hex.words.WordReplacementsPage
import ly.anoma.hex.words.WordsFilePage
import ly.anoma.hex.words.WordsRows
import ly.anoma.hex.words.WordsStore

private enum class Page(val title: Int) {
    Home(R.string.app_name), Dictation(R.string.settings_dictation), Keyboard(R.string.settings_keyboard), Privacy(R.string.settings_privacy),
    Labs(R.string.settings_labs), Studio(R.string.studio),
    Language(R.string.settings_dictation_language), Layout(R.string.settings_keyboard_layout), Height(R.string.settings_keyboard_height),
    Styles(R.string.settings_style),
    Policy(R.string.settings_privacy_policy), Licences(R.string.settings_licences), Licence(R.string.settings_licences),
    Diagnostics(R.string.diagnostics),
    Replacements(R.string.words_replacements), WordsFile(R.string.words_file), KeyColors(R.string.key_color),
    HoldDelays(R.string.hold_delay), Holds(R.string.hold_space), Sounds(R.string.dictation_sound);
    val parent get() = when (this) {
        Diagnostics, KeyColors, HoldDelays, Holds, Sounds -> Labs
        Language, Styles, Replacements, WordsFile -> Dictation
        Layout, Height -> Keyboard
        Policy, Licences -> Privacy
        Licence -> Licences
        else -> Home
    }
}

/** A dictation style's name, in the app and the keyboard's menu. */
internal val Style.label get() = when (this) {
    Style.Polished -> R.string.style_polished
    Style.Casual -> R.string.style_casual
    Style.Notes -> R.string.style_notes
    Style.Verbatim -> R.string.style_verbatim
}

/** A Settings › Keyboard › Height step's name, as Gboard names its keyboard heights. */
internal val KeyboardHeight.label get() = when (this) {
    KeyboardHeight.ExtraShort -> R.string.keyboard_height_extra_short
    KeyboardHeight.Short -> R.string.keyboard_height_short
    KeyboardHeight.MidShort -> R.string.keyboard_height_mid_short
    KeyboardHeight.Normal -> R.string.keyboard_height_normal
    KeyboardHeight.MidTall -> R.string.keyboard_height_mid_tall
    KeyboardHeight.Tall -> R.string.keyboard_height_tall
    KeyboardHeight.ExtraTall -> R.string.keyboard_height_extra_tall
}

/** A Labs › Keyboard › Hold delay step's name. */
internal val HoldDelay.label get() = when (this) {
    HoldDelay.VeryShort -> R.string.hold_delay_very_short
    HoldDelay.Short -> R.string.hold_delay_short
    HoldDelay.Default -> R.string.hold_delay_default
    HoldDelay.Long -> R.string.hold_delay_long
    HoldDelay.Custom -> R.string.hold_delay_custom
}

/** A Labs › Keyboard › Hold space choice's name. */
internal val HoldSpace.label get() = when (this) {
    HoldSpace.Languages -> R.string.hold_space_languages
    HoldSpace.Cursor -> R.string.hold_space_cursor_choice
    HoldSpace.Dictation -> R.string.hold_space_dictation
}

/** A Labs › Keyboard › Hold space choice's line under its name. */
private val HoldSpace.detail get() = when (this) {
    HoldSpace.Languages -> R.string.hold_space_languages_detail
    HoldSpace.Cursor -> R.string.hold_space_cursor_detail_choice
    HoldSpace.Dictation -> R.string.hold_space_dictation_detail
}

/** Licence files the credits name, in the order they appear in assets/licenses. */
private fun licenceFiles(context: Context) =
    context.assets.list("licenses").orEmpty().filter { it != "credits.txt" }.sorted()

@Composable
internal fun HexSettings(setup: Setup, speech: SpeechPreferences, typing: TypingPreferences,
                         phase: SpeechPhase, transcript: String,
                         notice: String?, dictate: () -> Unit, cancel: () -> Unit, clear: () -> Unit, setupPage: (Int) -> Unit,
                         systemSettings: () -> Unit, startPage: String? = null) {
    var page by rememberSaveable {
        mutableStateOf(when (startPage) {
            MainActivity.PAGE_KEYBOARD -> Page.Keyboard
            "studio", PACKS -> Page.Studio
            MainActivity.PAGE_DIAGNOSTICS -> if (BuildConfig.DIAGNOSTICS) Page.Diagnostics else Page.Home
            else -> Page.Home
        })
    }
    var licence by rememberSaveable { mutableStateOf("") }
    var practice by remember { mutableStateOf("") }
    val context = LocalContext.current
    // The activity and the IME write the same preferences.
    // Observe them even while trying the keyboard inside this page.
    var revision by remember { mutableIntStateOf(0) }
    DisposableEffect(context) {
        val stores = listOf("speech", "typing", AdaptiveTouchStore.FILE, ModelChoiceStore.FILE).map { context.getSharedPreferences(it, Context.MODE_PRIVATE) }
        val changed = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> revision++ }
        stores.forEach { it.registerOnSharedPreferenceChangeListener(changed) }
        onDispose { stores.forEach { it.unregisterOnSharedPreferenceChangeListener(changed) } }
    }
    val automatic = remember(revision, LocalConfiguration.current) { speech.spoken }
    // What Automatic dictates in: one language, or with Labs › Automatic listens for the language those it chooses among.
    val automaticChoices = remember(revision, LocalConfiguration.current) { speech.automaticCandidates }
    val listenForLanguage = remember(revision) { speech.listenForLanguage }
    val selectedLanguage = remember(revision) { speech.language }
    val listening = selectedLanguage == null && automaticChoices.size > 1
    val languageList = automaticChoices.joinToString(stringResource(R.string.language_list_separator)) { it.label }
    val selectedLayout = remember(revision) { typing.layout?.takeIf { !it.labs || (it == Spoken.Arabic && typing.arabicLayout) } }
    val height = remember(revision) { typing.height }
    // Labs › Keyboard › Custom height: its percent stands in for Height's step while it is on.
    val customHeight = remember(revision) { if (typing.customHeight) typing.customHeightPercent else null }
    val style = remember(revision) { speech.style }
    val translate = remember(revision) { speech.translation }
    val translatable = remember(revision, LocalConfiguration.current) { speech.translatable }
    val clean = remember(revision) { speech.clean }
    // Cleanup repairs English, Spanish, German and Norwegian. Automatic can choose among several:
    // one without rules is enough that a switch reading On would promise a cleanup nothing runs.
    val cleanAvailable = remember(revision, LocalConfiguration.current) {
        (if (selectedLanguage != null) listOf(selectedLanguage) else automaticChoices).all { SpokenCleanup.supports(it.code) }
    }
    val lowercase = remember(revision) { speech.lowercase }
    val endWithPeriod = remember(revision) { speech.endWithPeriod }
    val formatLists = remember(revision) { speech.formatLists }
    val spokenPunctuation = remember(revision) { speech.spokenPunctuation }
    val customVocabulary = remember(revision) { speech.customVocabulary }
    // An import or its Undo changes the terms under the editor, so it reloads them.
    val words = remember(context) { WordsStore(context) }
    val imports = remember(revision) { words.imports }
    var vocabularyDraft by remember(imports) { mutableStateOf(speech.vocabularyTerms.joinToString("\n")) }
    val signature = remember(revision) { speech.signature }
    val signatureSameLine = remember(revision) { speech.signatureSameLine }
    val learnFixes = remember(revision) { speech.learnFixes }
    val fixStore = remember(context) { DictationFixStore(context) }
    val learnedFixes = remember(revision, learnFixes) { if (learnFixes) fixStore.learned() else emptyList() }
    val disabledFixes = remember(revision, learnFixes) { if (learnFixes) fixStore.disabled() else emptySet() }
    // The lab off stops learning and applying, not the records already on the phone: Delete stays reachable.
    val storedFixes = remember(revision) { fixStore.hasRecords() }
    var forgetting by remember { mutableStateOf(false) }
    var signatureDraft by remember { mutableStateOf(speech.signatureText) }
    val emojiSuggestions = remember(revision) { typing.emojiSuggestions }
    val emojiSearch = remember(revision) { typing.emojiSearch }
    val emojiFavourites = remember(revision) { typing.emojiFavourites }
    val calculatorHints = remember(revision) { typing.calculatorHints }
    val keyboardTools = remember(revision) { typing.keyboardTools }
    val toolsBetweenWords = remember(revision) { typing.toolsBetweenWords }
    val clipboardHistory = remember(revision) { typing.clipboardHistory }
    val offerCopied = remember(revision) { typing.offerCopied }
    val smartQuotes = remember(revision) { typing.smartQuotes }
    val swipeDeleteLetters = remember(revision) { typing.swipeDeleteLetters }
    val holdSpace = remember(revision) { typing.holdSpace }
    val marksTakeFixSpace = remember(revision) { typing.marksTakeFixSpace }
    val marksKeepSpace = remember(revision) { typing.marksKeepSpace }
    val holdClick = remember(revision) { typing.holdClick }
    val slideTicks = remember(revision) { typing.slideTicks }
    val closingQuoteTakesSpace = remember(revision) { typing.closingQuoteTakesSpace }
    val swiftKeyLayout = remember(revision) { typing.swiftKeyLayout }
    val compactGerman = remember(revision) { typing.compactGerman }
    val hungarianQwerty = remember(revision) { typing.hungarianQwerty }
    val arabicLayout = remember(revision) { typing.arabicLayout }
    val learnWords = remember(revision) { typing.learnWords }
    val adaptiveTouch = remember(revision) { typing.adaptiveTouch }
    val fastTaps = remember(revision) { typing.fastTaps }
    val letterSpaces = remember(revision) { typing.letterSpaces }
    val shiftedWords = remember(revision) { typing.shiftedWords }
    // Labs › Keyboard › Adaptive touch: how far it has learned (labelled taps on one key plane, and whether any reads your
    // own centres), and whether the phone keeps averages, which Reset touch learning removes even with the lab off.
    val touchStatus = remember(revision, adaptiveTouch) {
        if (adaptiveTouch) AdaptiveTouchStore.get(context).let { it.taps to it.anyActive } else null
    }
    val touchStored = remember(revision) { AdaptiveTouchStore.stored(context) }
    var resettingTouch by remember { mutableStateOf(false) }
    val passwordManager = remember(revision) { typing.passwordManagerSuggestions }
    val voiceOnly = remember(revision) { typing.voiceOnly }
    val voiceBarFromMenu = remember(revision) { typing.voiceBarFromMenu }
    val voiceBarFirst = remember(revision) { typing.voiceBarFirst }
    val hexKeyLeft = remember(revision) { typing.hexKeyLeft }
    val volumeInMenu = remember(revision) { typing.volumeInMenu }
    val recentLanguagesFirst = remember(revision) { typing.recentLanguagesFirst }
    // Labs › Dictate from Quick Settings is the tile service's enabled state, not a preference.
    var quickDictation by remember { mutableStateOf(QuickDictation.enabled(context)) }
    // Labs › Keyboard › Answer apps' speech requests is the speech activity's enabled state, not a preference.
    var speechRequests by remember { mutableStateOf(SpeechRequests.enabled(context)) }
    // Labs › Dictation › Speech recognizer for apps is the recognition service's enabled state, not a preference.
    var speechRecognizer by remember { mutableStateOf(SpeechRecognizerLab.enabled(context)) }
    val dictationSounds = remember(revision) { speech.dictationSounds }
    val soundSet = remember(revision) { speech.soundSet }
    val keyColors = remember(revision) { typing.keyColors }
    val keyColor = remember(revision) { typing.keyColor }
    val hardwareKeyboard = remember(revision) { typing.hardwareKeyboard }
    val holdDelay = remember(revision) { typing.holdDelay }
    val testOnHome = remember(revision) { typing.testKeyboardOnHome }
    val voiceButton = remember(revision) { typing.voiceButton }
    // A hidden field or leaving Labs shows the saved line again, never an unsaved draft.
    LaunchedEffect(page, signature) { if (page != Page.Labs || !signature) signatureDraft = speech.signatureText }
    LaunchedEffect(page, learnFixes) { if (page != Page.Labs || !learnFixes) forgetting = false }
    LaunchedEffect(page) { if (page != Page.Labs) resettingTouch = false }
    val autoCapitalize = remember(revision) { typing.autoCapitalize }
    val autocorrect = remember(revision) { typing.autocorrect }
    val swearWords = remember(revision) { typing.suggestSwearWords }
    val spatial = remember(revision) { typing.spatial }
    val swipe = remember(revision) { typing.swipe }
    val popups = remember(revision) { typing.popups }
    val haptics = remember(revision) { typing.haptics }
    val letterSymbols = remember(revision) { typing.letterSymbols }
    val numberRow = remember(revision) { typing.numberRow }
    val localCurrency = remember(revision) { typing.localCurrency }
    var copied by remember(transcript) { mutableStateOf(false) }
    fun open(next: Page) {
        if (phase != SpeechPhase.Idle) cancel(); page = next
    }
    var tool by rememberSaveable { mutableStateOf(PACKS.takeIf { startPage == PACKS }) }
    var studioParent by rememberSaveable { mutableStateOf(Page.Home) }
    var query by rememberSaveable { mutableStateOf("") }
    var searchResult by rememberSaveable { mutableStateOf<Page?>(null) }
    var fromStudio by rememberSaveable { mutableStateOf(false) }
    var panel by rememberSaveable { mutableStateOf<AppearancePanel?>(null) }
    fun studio(name: String? = null) {
        fromStudio = page == Page.Studio
        if (!fromStudio) studioParent = page
        tool = name
        open(Page.Studio)
    }
    fun back() {
        when {
            panel != null -> panel = null
            page == Page.Studio && tool != null && fromStudio -> tool = null
            page == Page.Studio -> { tool = null; open(studioParent) }
            page == searchResult -> { searchResult = null; studioParent = Page.Home; open(Page.Studio) }
            else -> open(page.parent)
        }
    }
    BackHandler(page != Page.Home) { back() }
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().background(colors.background).safeDrawingPadding(),
        contentAlignment = Alignment.TopCenter) {
        if (page == Page.Studio && tool == PACKS) {
            OfflineModels { back() }
        } else key(page, tool) {
            val scroll = key(panel) { rememberScrollState() }
            Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().verticalScroll(scroll)
                .padding(horizontal = 16.dp).padding(top = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (page == Page.Home) {
                        SettingsMark()
                        Column {
                            SettingsHeading(stringResource(page.title))
                            if (setup.chosen) Label("On-device typing  ·  No account", size = 14, muted = true, lines = Int.MAX_VALUE)
                        }
                    } else {
                        SettingsBackButton { back() }
                        SettingsHeading(when {
                            page == Page.Licence -> licence
                            panel != null -> requireNotNull(panel).title
                            page == Page.Studio && tool != null -> tool.orEmpty()
                            else -> stringResource(page.title)
                        })
                    }
                }
                when (page) {
                    Page.Studio -> if (tool == APPEARANCE) {
                        ThemeStudio(panel, revision) { panel = it }
                    } else StudioPage(tool, query, { query = it }, { studio(it) }) {
                        val destination = Page.valueOf(it)
                        searchResult = destination
                        open(destination)
                    }
                    Page.Home -> {
                        if (!setup.chosen) Card {
                            Entry(pluralStringResource(R.plurals.home_finish_setup, 1, 1), action = { setupPage(1) })
                        }
                        val icons = LocalIcons.current
                        FilledTonalButton(onClick = { query = ""; studio() },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp)) {
                            Icon(painterResource(icons.actionSearch), null, Modifier.size(24.dp))
                            Spacer(Modifier.width(14.dp))
                            Text("Search settings and tools", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            SettingsLink(APPEARANCE, "Colors, fonts, icons and key shapes", icons.palette, 0, 3) { studio(APPEARANCE) }
                            SettingsLink(REACH, "One hand, split layout and cursor control", icons.reach, 1, 3) { studio(REACH) }
                            SettingsLink(stringResource(Page.Keyboard.title), "Layout, corrections and key sounds", icons.keyboard, 2, 3) { open(Page.Keyboard) }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            SettingsLink(PACKS, "Dictionaries, dictation and rewriting", icons.packs, 0, 4) { studio(PACKS) }
                            SettingsLink(stringResource(Page.Dictation.title), "Dictate or change voice settings", icons.mic, 1, 4) { open(Page.Dictation) }
                            SettingsLink(stringResource(Page.Privacy.title), "Stored data and permissions", icons.lock, 2, 4) { open(Page.Privacy) }
                            SettingsLink(stringResource(Page.Labs.title), "Advanced settings", icons.labs, 3, 4) { open(Page.Labs) }
                        }
                        if (testOnHome) PracticeCard(practice) { practice = it }
                    }
                    Page.Dictation -> {
                        HomeDictationBar(phase, dictate, cancel)
                        if (transcript.isNotEmpty()) Card {
                            SelectionContainer { Label(transcript, mod = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp), lines = Int.MAX_VALUE) }
                            // iPhone Hex's Copy and Clear. Android 13 and later show their own copied preview.
                            Row(Modifier.padding(horizontal = 4.dp)) {
                                Action(stringResource(if (copied) R.string.home_copied else R.string.home_copy)) {
                                    context.getSystemService(ClipboardManager::class.java)
                                        ?.setPrimaryClip(hexClip(context.getString(R.string.app_name), transcript))
                                    copied = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                                }
                                Action(stringResource(R.string.home_clear), clear)
                            }
                        }
                        if (notice != null) Label(notice, muted = true, size = 14, lines = 3)
                        Card {
                            Entry(stringResource(R.string.settings_style), value = stringResource(style.label), action = { open(Page.Styles) })
                            Rule(); Toggle(stringResource(R.string.dictation_lowercase), stringResource(R.string.dictation_lowercase_detail),
                                lowercase) { speech.lowercase = it }
                            Rule(); Toggle(stringResource(R.string.dictation_format_lists), stringResource(R.string.dictation_format_lists_detail),
                                formatLists) { speech.formatLists = it }
                            Rule(); Toggle(stringResource(R.string.dictation_spoken_punctuation), stringResource(R.string.dictation_spoken_punctuation_detail),
                                spokenPunctuation) { speech.spokenPunctuation = it }
                            Rule(); Toggle(stringResource(R.string.dictation_end_with_period), stringResource(R.string.dictation_end_with_period_detail),
                                endWithPeriod) { speech.endWithPeriod = it }
                            Rule(); Entry(stringResource(R.string.settings_dictation_language),
                                if (selectedLanguage == null) languageList else null,
                                selectedLanguage?.label ?: stringResource(R.string.settings_automatic), { open(Page.Language) })
                        }
                        Card {
                            // Whisper translates only into English, and Hex offers it only for Spanish: say which pair, and when
                            // the Dictation language means the switch does nothing.
                            Toggle(stringResource(R.string.settings_translate), stringResource(when {
                                !translatable -> R.string.settings_translate_needs_spanish
                                listening -> R.string.settings_translate_heard
                                else -> R.string.settings_translate_detail
                            }), translate, noteLines = 3) { speech.translation = it }
                            Rule(); Toggle(stringResource(R.string.settings_clean),
                                stringResource(if (cleanAvailable) R.string.settings_clean_detail else R.string.settings_clean_unavailable),
                                clean && cleanAvailable, enabled = cleanAvailable) { speech.clean = it }
                            Rule(); Toggle(stringResource(R.string.dictation_vocabulary), stringResource(R.string.dictation_vocabulary_detail),
                                customVocabulary) { speech.customVocabulary = it }
                            if (customVocabulary) {
                                val ink = colors.onSurface
                                BasicTextField(value = vocabularyDraft, onValueChange = {
                                    vocabularyDraft = it; speech.vocabularyTerms = it.split('\n'); words.edited()
                                }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 14.dp),
                                    textStyle = TextStyle(color = ink, fontFamily = appFontFamily, fontSize = 16.sp),
                                    cursorBrush = SolidColor(ink), decorationBox = { field ->
                                        Box { if (vocabularyDraft.isEmpty()) Label(stringResource(R.string.dictation_vocabulary_hint), muted = true); field() }
                                    })
                            }
                            WordsRows(speech, words, revision, customVocabulary, { open(Page.Replacements) }, { open(Page.WordsFile) })
                        }
                        Card {
                            Entry(PACKS, "Download or import a voice model", action = { studio(PACKS) })
                        }
                    }
                    Page.Keyboard -> {
                        Card {
                            Entry(stringResource(R.string.settings_keyboard_layout),
                                if (selectedLayout == null) stringResource(R.string.settings_layout_follows, automatic.label) else null,
                                selectedLayout?.label ?: stringResource(R.string.settings_automatic), { open(Page.Layout) })
                            Rule(); Entry(stringResource(R.string.settings_keyboard_height),
                                value = if (customHeight != null) stringResource(R.string.custom_height_percent, customHeight) else stringResource(height.label),
                                action = { open(Page.Height) })
                        }
                        Card {
                            Toggle(stringResource(R.string.settings_auto_capitalisation), stringResource(R.string.settings_auto_capitalisation_detail),
                                autoCapitalize) { typing.autoCapitalize = it }
                            Rule(); Toggle(stringResource(R.string.settings_autocorrect), stringResource(R.string.settings_autocorrect_detail), autocorrect) { typing.autocorrect = it }
                            // Shown under Autocorrect while it is on, as on iPhone (it was alone on an Experiments page, on by default).
                            if (autocorrect) { Rule(); Toggle(stringResource(R.string.settings_spatial), stringResource(R.string.settings_spatial_detail), spatial) { typing.spatial = it } }
                            Rule(); Toggle(stringResource(R.string.settings_swipe), stringResource(R.string.settings_swipe_detail), swipe) { typing.swipe = it }
                            Rule(); Toggle(stringResource(R.string.settings_swear_words), stringResource(R.string.settings_swear_words_detail), swearWords) { typing.suggestSwearWords = it }
                            Rule(); Entry("Private dictionary", "Manage words and shortcuts", action = { studio("Private data") })
                        }
                        Card {
                            KeyClickRows(typing, revision)
                            Rule(); Toggle(stringResource(R.string.settings_popups), stringResource(R.string.settings_popups_detail), popups) { typing.popups = it }
                            Rule(); Toggle(stringResource(R.string.settings_haptics), stringResource(R.string.settings_haptics_detail), haptics) { typing.haptics = it }
                            Rule()
                            Toggle("Show microphone key", "Typing works without microphone permission.",
                                voiceButton) { typing.voiceButton = it }
                        }
                        // With Labs › Keyboard › Test keyboard on Home, the field is on Home instead.
                        if (!testOnHome) PracticeCard(practice) { practice = it }
                        Card {
                            Entry("Android keyboard settings", value = "↗", action = systemSettings)
                            Rule(); Entry(stringResource(R.string.home_run_setup), action = { setupPage(1) })
                        }
                    }
                    Page.Privacy -> {
                        // A statement, not rows that look tappable.
                        // The promise is never cut short: it wraps, with the lock beside its first line.
                        Row(verticalAlignment = Alignment.Top) {
                            Image(painterResource(LocalIcons.current.lock), null, Modifier.padding(top = 3.dp).size(15.dp), colorFilter = ColorFilter.tint(colors.onSurface))
                            Spacer(Modifier.width(8.dp)); Label("Typing and voice stay on device. Kern uses the internet only for approved pack downloads.", weight = FontWeight.Medium, lines = Int.MAX_VALUE)
                        }
                        Label("The app you type in receives your text. Clipboard history, learned words and voice corrections are optional. Avoid them in sensitive apps.", muted = true, lines = Int.MAX_VALUE)
                        Card { Entry("Manage stored data", action = { studio("Private data") }) }
                        Card {
                            Entry(stringResource(R.string.settings_privacy_policy), action = { open(Page.Policy) })
                            Rule(); Entry(stringResource(R.string.settings_licences), action = { open(Page.Licences) })
                        }
                    }
                    Page.Diagnostics -> if (BuildConfig.DIAGNOSTICS) DiagnosticsPage()
                    Page.Replacements -> WordReplacementsPage(speech, words, revision)
                    Page.WordsFile -> WordsFilePage(speech, words, revision)
                    Page.Labs -> {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Label(stringResource(R.string.labs_dictation), muted = true, size = 14,
                                mod = Modifier.padding(start = 16.dp))
                            Card {
                                Entry(PACKS, "Download or import a voice model", action = { studio(PACKS) })
                                Rule()
                                // Labs › Automatic listens for the language: off, Automatic dictates in one language, as before.
                                Toggle(stringResource(R.string.listen_for_language), stringResource(R.string.listen_for_language_detail),
                                    listenForLanguage, noteLines = Int.MAX_VALUE) { speech.listenForLanguage = it }
                                Rule()
                                // Labs › Learn from my fixes: off, the keyboard tracks nothing, applies nothing and
                                // offers no hints; on, the learned word pairs are listed with a switch each.
                                Toggle(stringResource(R.string.learn_fixes), stringResource(R.string.learn_fixes_detail),
                                    learnFixes, noteLines = Int.MAX_VALUE) {
                                    speech.learnFixes = it
                                    if (!it) forgetting = false
                                }
                                if (learnFixes) {
                                    if (learnedFixes.isEmpty()) {
                                        Rule()
                                        Label(stringResource(R.string.learn_fixes_empty), muted = true, size = 13,
                                            lines = Int.MAX_VALUE, mod = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
                                    } else {
                                        learnedFixes.forEach { fix ->
                                            Rule()
                                            Toggle(fix.heard + " → " + fix.meant,
                                                stringResource(R.string.learn_fixes_count, fix.count),
                                                fix.id !in disabledFixes) { on -> fixStore.disable(fix.id, !on) }
                                        }
                                    }
                                }
                                if (learnFixes || storedFixes) {
                                    Rule()
                                    if (forgetting) {
                                        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
                                            .padding(start = 16.dp, end = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically) {
                                            Label(stringResource(R.string.learn_fixes_delete_confirm), size = 14,
                                                lines = 2, mod = Modifier.weight(1f))
                                            Action(stringResource(R.string.learn_fixes_cancel)) { forgetting = false }
                                            Action(stringResource(R.string.learn_fixes_delete_action)) {
                                                fixStore.clear(); AdaptiveTouchStore.clear(context); typing.forgetFastTapsGain()
                                                forgetting = false
                                            }
                                        }
                                    } else {
                                        Entry(stringResource(R.string.learn_fixes_delete), action = { forgetting = true })
                                    }
                                }
                                Rule()
                                Toggle(stringResource(R.string.quick_dictation), stringResource(R.string.quick_dictation_detail),
                                    quickDictation, noteLines = Int.MAX_VALUE) {
                                    QuickDictation.setEnabled(context, it); quickDictation = it
                                }
                                Rule()
                                Toggle(stringResource(R.string.speech_recognizer), stringResource(R.string.speech_recognizer_detail),
                                    speechRecognizer, noteLines = Int.MAX_VALUE) {
                                    SpeechRecognizerLab.setEnabled(context, it); speechRecognizer = it
                                }
                                Rule()
                                // Labs › Dictation sounds: off, dictation is silent and no sound is loaded.
                                DictationSoundRows(dictationSounds, soundSet, { speech.dictationSounds = it }) { open(Page.Sounds) }
                            }
                            Label(stringResource(R.string.labs_output), muted = true, size = 14,
                                mod = Modifier.padding(start = 16.dp))
                            Card {
                                Toggle(stringResource(R.string.signature), stringResource(R.string.signature_detail),
                                    signature) { speech.signature = it }
                                if (signature) {
                                    Rule()
                                    val ink = colors.onSurface
                                    val problem = Signature.textProblem(signatureDraft)
                                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        BasicTextField(value = signatureDraft, onValueChange = {
                                            signatureDraft = it
                                            // An invalid draft never replaces the saved line.
                                            if (Signature.textProblem(it) == null) speech.signatureText = it.trim()
                                        }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                                            textStyle = TextStyle(color = ink, fontFamily = appFontFamily, fontSize = 16.sp),
                                            cursorBrush = SolidColor(ink), decorationBox = { field ->
                                                Box { if (signatureDraft.isEmpty()) Label(Signature.DEFAULT_TEXT, muted = true); field() }
                                            })
                                        if (problem != null) Label(stringResource(when (problem) {
                                            Signature.Problem.Line -> R.string.signature_one_line
                                            Signature.Problem.Length -> R.string.signature_too_long
                                        }), size = 13, muted = true)
                                    }
                                    Rule()
                                    Toggle(stringResource(R.string.signature_same_line), null,
                                        signatureSameLine) { speech.signatureSameLine = it }
                                }
                            }
                            Label(stringResource(R.string.labs_keyboard), muted = true, size = 14,
                                mod = Modifier.padding(start = 16.dp))
                            Card {
                                // Labs › Keyboard › Hardware keyboard: off, Android hides the input view with a
                                // physical keyboard attached and no key of it is read.
                                Toggle(stringResource(R.string.hardware_keyboard), stringResource(R.string.hardware_keyboard_detail),
                                    hardwareKeyboard, noteLines = Int.MAX_VALUE) { typing.hardwareKeyboard = it }
                                Rule()
                                Toggle(stringResource(R.string.letter_symbols), stringResource(R.string.letter_symbols_detail),
                                    letterSymbols) { typing.letterSymbols = it }
                                Rule()
                                Toggle(stringResource(R.string.number_row), stringResource(R.string.number_row_detail),
                                    numberRow) { typing.numberRow = it }
                                Rule()
                                Toggle(stringResource(R.string.local_currency), stringResource(R.string.local_currency_detail),
                                    localCurrency) { typing.localCurrency = it }
                                Rule()
                                Toggle(stringResource(R.string.emoji_suggestions), stringResource(R.string.emoji_suggestions_detail),
                                    emojiSuggestions) { typing.emojiSuggestions = it }
                                Rule()
                                // Labs › Keyboard › Emoji search: off, the emoji panel has no search bar.
                                Toggle(stringResource(R.string.emoji_search), stringResource(R.string.emoji_search_detail),
                                    emojiSearch) { typing.emojiSearch = it }
                                Rule()
                                // Labs › Keyboard › Emoji favourites: off, the panel is the picker's alone and no pins are read.
                                Toggle(stringResource(R.string.emoji_favourites), stringResource(R.string.emoji_favourites_detail),
                                    emojiFavourites, noteLines = Int.MAX_VALUE) { typing.emojiFavourites = it }
                                Rule()
                                Toggle(stringResource(R.string.keyboard_tools), stringResource(R.string.keyboard_tools_detail),
                                    keyboardTools) { typing.keyboardTools = it }
                                Rule()
                                Toggle("Calculator suggestions", "Show a local result above the keys when you pause after a calculation or conversion. Tap to review.",
                                    calculatorHints, noteLines = Int.MAX_VALUE) { typing.calculatorHints = it }
                                Rule()
                                // Labs › Keyboard › Keyboard tools between words: needs Keyboard tools; off, the strip is as before.
                                Toggle(stringResource(R.string.tools_between_words), stringResource(R.string.tools_between_words_detail),
                                    toolsBetweenWords, noteLines = Int.MAX_VALUE) { typing.toolsBetweenWords = it }
                                Rule()
                                Toggle(stringResource(R.string.smart_quotes), stringResource(R.string.smart_quotes_detail),
                                    smartQuotes) { typing.smartQuotes = it }
                                Rule()
                                Toggle(stringResource(R.string.swipe_delete_letters), stringResource(R.string.swipe_delete_letters_detail),
                                    swipeDeleteLetters) { typing.swipeDeleteLetters = it }
                                Rule()
                                DeleteWordsRows(typing, revision)
                                Rule()
                                // Labs › Keyboard › Hold delay: Default is today's timing, so it is the lab off.
                                Entry(stringResource(R.string.hold_delay), stringResource(R.string.hold_delay_detail),
                                    value = if (holdDelay == HoldDelay.Custom) stringResource(R.string.hold_delay_millis, typing.holdKeysMillis)
                                        else stringResource(holdDelay.label), action = { open(Page.HoldDelays) })
                                Rule()
                                // Labs › Keyboard › Hold space: Change language is what a hold has always done, so it is the lab off.
                                Entry(stringResource(R.string.hold_space), stringResource(R.string.hold_space_detail),
                                    value = stringResource(holdSpace.label), action = { open(Page.Holds) })
                                Rule()
                                ImportedWordsRows(typing, revision)
                                Rule()
                                Toggle(stringResource(R.string.marks_take_fix_space), stringResource(R.string.marks_take_fix_space_detail),
                                    marksTakeFixSpace) { typing.marksTakeFixSpace = it }
                                Rule()
                                Toggle(stringResource(R.string.marks_keep_space), stringResource(R.string.marks_keep_space_detail),
                                    marksKeepSpace) { typing.marksKeepSpace = it }
                                Rule()
                                Toggle(stringResource(R.string.hold_click), stringResource(R.string.hold_click_detail),
                                    holdClick) { typing.holdClick = it }
                                Rule()
                                Toggle(stringResource(R.string.slide_ticks), stringResource(R.string.slide_ticks_detail),
                                    slideTicks) { typing.slideTicks = it }
                                Rule()
                                Toggle(stringResource(R.string.closing_quote_takes_space), stringResource(R.string.closing_quote_takes_space_detail),
                                    closingQuoteTakesSpace) { typing.closingQuoteTakesSpace = it }
                                Rule()
                                Toggle(stringResource(R.string.swiftkey_layout), stringResource(R.string.swiftkey_layout_detail),
                                    swiftKeyLayout) { typing.swiftKeyLayout = it }
                                Rule()
                                Toggle(stringResource(R.string.compact_german), stringResource(R.string.compact_german_detail),
                                    compactGerman) { typing.compactGerman = it }
                                Rule()
                                Toggle(stringResource(R.string.hungarian_qwerty), stringResource(R.string.hungarian_qwerty_detail),
                                    hungarianQwerty) { typing.hungarianQwerty = it }
                                // Labs › Keyboard › Arabic layout: off, العربية is not listed in Keyboard › Keyboard layout,
                                // and a layout chosen before is kept until the lab is on again.
                                Toggle(stringResource(R.string.arabic_layout), stringResource(R.string.arabic_layout_detail),
                                    arabicLayout, noteLines = Int.MAX_VALUE) { typing.arabicLayout = it }
                                Rule()
                                Toggle(stringResource(R.string.learn_words), stringResource(R.string.learn_words_detail),
                                    learnWords) { typing.learnWords = it }
                                Rule()
                                // Labs › Keyboard › Looser fast taps: off, every tap is read with the same spread, nothing is tuned,
                                // and what it tuned is forgotten.
                                Toggle(stringResource(R.string.fast_taps), stringResource(R.string.fast_taps_detail),
                                    fastTaps, noteLines = Int.MAX_VALUE) { typing.fastTaps = it; if (!it) typing.forgetFastTapsGain() }
                                Rule()
                                Toggle(stringResource(R.string.letter_spaces), stringResource(R.string.letter_spaces_detail),
                                    letterSpaces) { typing.letterSpaces = it }
                                Rule()
                                Toggle(stringResource(R.string.shifted_words), stringResource(R.string.shifted_words_detail),
                                    shiftedWords) { typing.shiftedWords = it }
                                Rule()
                                // Labs › Keyboard › Adaptive touch: off, the keys read the drawn centres and learn nothing;
                                // what was learned stays on the phone until Reset touch learning or Delete what Hex learned.
                                Toggle(stringResource(R.string.adaptive_touch), stringResource(R.string.adaptive_touch_detail),
                                    adaptiveTouch, noteLines = Int.MAX_VALUE) { typing.adaptiveTouch = it }
                                touchStatus?.let { (taps, active) ->
                                    Label(if (active) stringResource(R.string.adaptive_touch_active) else stringResource(
                                        R.string.adaptive_touch_learning, minOf(taps, AdaptiveTouchModel.ACTIVE_TAPS), AdaptiveTouchModel.ACTIVE_TAPS),
                                        muted = true, size = 13, mod = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp))
                                }
                                if (adaptiveTouch || touchStored) {
                                    Rule()
                                    if (resettingTouch) {
                                        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 16.dp, end = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically) {
                                            Label(stringResource(R.string.adaptive_touch_reset_confirm), size = 14, lines = 2,
                                                mod = Modifier.weight(1f))
                                            Action(stringResource(R.string.learn_fixes_cancel)) { resettingTouch = false }
                                            Action(stringResource(R.string.adaptive_touch_reset_action)) {
                                                AdaptiveTouchStore.clear(context); resettingTouch = false
                                            }
                                        }
                                    } else {
                                        Entry(stringResource(R.string.adaptive_touch_reset), action = { resettingTouch = true })
                                    }
                                }
                                Rule()
                                // Labs › Keyboard › Clipboard history: off deletes every kept text at once, as its line says.
                                Toggle(stringResource(R.string.clipboard_history), stringResource(R.string.clipboard_history_detail),
                                    clipboardHistory, noteLines = Int.MAX_VALUE) {
                                    typing.clipboardHistory = it
                                    if (it) ClipboardHistory.begin(context) else ClipboardHistory.deleteAll(context)
                                }
                                Rule()
                                // Labs › Keyboard › Offer what I just copied: reads only what Clipboard history keeps.
                                Toggle(stringResource(R.string.offer_copied), stringResource(R.string.offer_copied_detail),
                                    offerCopied, noteLines = Int.MAX_VALUE) { typing.offerCopied = it }
                                Rule()
                                Toggle(stringResource(R.string.password_manager_suggestions),
                                    stringResource(R.string.password_manager_suggestions_detail),
                                    passwordManager) { typing.passwordManagerSuggestions = it }
                                Rule()
                                Toggle(stringResource(R.string.voice_only_mode), stringResource(R.string.voice_only_detail),
                                    voiceOnly, noteLines = Int.MAX_VALUE) {
                                    typing.voiceOnly = it; VoiceOnly.setEnabledFromSettings(context, it)
                                }
                                Rule()
                                Toggle(stringResource(R.string.speech_requests), stringResource(R.string.speech_requests_detail),
                                    speechRequests, noteLines = Int.MAX_VALUE) {
                                    SpeechRequests.setEnabled(context, it); speechRequests = it
                                }
                                Rule()
                                // Labs › Keyboard › Voice bar from the Hex menu: off, the Hex menu has no Voice only.
                                Toggle(stringResource(R.string.voice_bar_from_menu), stringResource(R.string.voice_bar_from_menu_detail),
                                    voiceBarFromMenu) { typing.voiceBarFromMenu = it }
                                Rule()
                                // Labs › Keyboard › Open as the voice bar: needs Voice bar from the Hex menu; off, the keys show as before.
                                Toggle(stringResource(R.string.voice_bar_first), stringResource(R.string.voice_bar_first_detail),
                                    voiceBarFirst, noteLines = Int.MAX_VALUE) { typing.voiceBarFirst = it }
                                Rule()
                                // Labs › Keyboard › Hex key on the left: off, the Hex key stays at the strip's right end.
                                Toggle(stringResource(R.string.hex_key_left), stringResource(R.string.hex_key_left_detail),
                                    hexKeyLeft) { typing.hexKeyLeft = it }
                                Rule()
                                // Labs › Keyboard › Volume in the Hex menu: off, the Hex menu has no Volume row.
                                Toggle(stringResource(R.string.volume_in_menu), stringResource(R.string.volume_in_menu_detail),
                                    volumeInMenu) { typing.volumeInMenu = it }
                                Rule()
                                // Labs › Keyboard › Recent languages first: off, the Language page keeps its fixed order.
                                Toggle(stringResource(R.string.recent_languages_first),
                                    stringResource(R.string.recent_languages_first_detail),
                                    recentLanguagesFirst) { typing.recentLanguagesFirst = it }
                                Rule()
                                // Labs › Keyboard › Keypress vibration strength: off, typing taps are the phone's usual tap.
                                KeyVibrationRows(typing, revision)
                                Rule()
                                // Labs › Keyboard › Custom height: off, the keys are Settings › Keyboard › Height's step.
                                CustomHeightRows(typing, revision)
                                Rule()
                                // Labs › Keyboard › Key colors: iPhone Hex's key themes, the keys only. Off, the keys are
                                // Automatic's whatever Color says; the choice is kept for the next time it is on.
                                Toggle(stringResource(R.string.key_colors), null, keyColors) { typing.keyColors = it }
                                if (keyColors) {
                                    Rule()
                                    Entry(stringResource(R.string.key_color), value = stringResource(keyColor.label),
                                        action = { open(Page.KeyColors) })
                                }
                                Rule()
                                Toggle(stringResource(R.string.test_keyboard_on_home), stringResource(R.string.test_keyboard_on_home_detail),
                                    testOnHome) { typing.testKeyboardOnHome = it }
                            }
                            // Hex Preview and debug builds only.
                            if (BuildConfig.DIAGNOSTICS) {
                                Label(stringResource(R.string.labs_troubleshooting), muted = true, size = 14,
                                    mod = Modifier.padding(start = 16.dp))
                                Card {
                                    Entry(stringResource(R.string.diagnostics), stringResource(R.string.diagnostics_detail),
                                        action = { open(Page.Diagnostics) })
                                }
                            }
                        }
                    }
                    // Gboard's list of heights, Normal in the middle; the keyboard changes the next time it opens. With Labs ›
                    // Keyboard › Custom height on, a step moves its slider there, and the step at its percent is ticked.
                    Page.Height -> Card(Modifier.selectableGroup()) {
                        KeyboardHeight.entries.forEachIndexed { i, it ->
                            if (i != 0) Rule()
                            val ticked = if (customHeight != null) it.percent == customHeight else it == height
                            Entry(stringResource(it.label), selected = ticked, action = {
                                typing.height = it
                                if (customHeight != null) typing.customHeightPercent = it.percent
                                open(Page.Keyboard)
                            })
                        }
                    }
                    Page.KeyColors -> Card(Modifier.selectableGroup()) {
                        KeyColor.entries.forEachIndexed { i, it ->
                            if (i != 0) Rule()
                            Entry(stringResource(it.label), selected = it == keyColor, action = { typing.keyColor = it; open(Page.Labs) })
                        }
                    }
                    Page.HoldDelays -> HoldDelayPage(typing, revision, holdDelay) { open(Page.Labs) }
                    Page.Holds -> Card(Modifier.selectableGroup()) {
                        HoldSpace.entries.forEachIndexed { i, it ->
                            if (i != 0) Rule()
                            Entry(stringResource(it.label), stringResource(it.detail),
                                selected = it == holdSpace, action = { typing.holdSpace = it; open(Page.Labs) })
                        }
                    }
                    Page.Sounds -> SoundSetPage(soundSet) { speech.soundSet = it }
                    Page.Styles -> Card(Modifier.selectableGroup()) {
                        Style.entries.forEachIndexed { i, it ->
                            if (i != 0) Rule()
                            Entry(stringResource(it.label), selected = it == style, action = { speech.style = it; open(Page.Dictation) })
                        }
                    }
                    Page.Language, Page.Layout -> Card(Modifier.selectableGroup()) {
                        val layout = page == Page.Layout
                        // Layouts and dictation languages are separate lists that happen to match today.
                        val choices: List<Triple<String?, Boolean, () -> Unit>> =
                            if (layout) (listOf(null) + Spoken.available(arabicLayout)).map { Triple(it?.label, it == selectedLayout, { typing.layout = it }) }
                            else (listOf(null) + DictationLanguage.entries).map { Triple(it?.label, it == selectedLanguage, { speech.language = it }) }
                        choices.forEachIndexed { i, (label, chosen, pick) ->
                            if (i != 0) Rule()
                            // Automatic dictates in one language it picks, never the one spoken: its entry says which, now.
                            // With Labs › Automatic listens for the language, it lists the ones it chooses among.
                            Entry(label ?: stringResource(R.string.settings_automatic),
                                if (label != null) null else if (layout) stringResource(R.string.settings_layout_automatic_detail)
                                else if (automaticChoices.size > 1) languageList
                                else languageList + " · " + stringResource(R.string.dictation_language_automatic_detail),
                                selected = chosen, action = { pick(); open(page.parent) })
                        }
                    }
                    Page.Policy, Page.Licences, Page.Licence -> {
                        val asset = when (page) { Page.Policy -> "privacy-policy.txt"; Page.Licences -> "licenses/credits.txt"; else -> "licenses/$licence" }
                        val text = remember(asset) { context.assets.open(asset).bufferedReader().use { it.readText() } }
                        SelectionContainer { Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { Document(text) } }
                        // The credits name these files; each opens here.
                        if (page == Page.Licences) Card {
                            licenceFiles(context).forEachIndexed { i, file ->
                                if (i != 0) Rule()
                                Entry(file, action = { licence = file; open(Page.Licence) })
                            }
                        }
                    }
                }
            }
        }
    }
}
