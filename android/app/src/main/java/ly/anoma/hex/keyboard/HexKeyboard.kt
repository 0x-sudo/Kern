package ly.anoma.hex.keyboard

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import android.inputmethodservice.InputMethodService
import android.util.Size
import android.util.TypedValue
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsetsController
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
import android.widget.inline.InlinePresentationSpec
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.common.TextViewStyle
import androidx.autofill.inline.common.ViewStyle
import androidx.autofill.inline.v1.InlineSuggestionUi
import kotlin.math.roundToInt
import ly.anoma.hex.BuildConfig
import ly.anoma.hex.MainActivity
import ly.anoma.hex.Profiles
import ly.anoma.hex.ProfileSelection
import ly.anoma.hex.TypingProfile
import ly.anoma.hex.R
import ly.anoma.hex.diagnostics.Diagnostics
import ly.anoma.hex.speech.LOW_MEMORY_NOTE
import ly.anoma.hex.speech.MIC_MUTED_NOTE
import ly.anoma.hex.speech.LocalSpeech
import ly.anoma.hex.speech.DictationFixStore
import ly.anoma.hex.speech.DictationPlace
import ly.anoma.hex.speech.MicCapture
import ly.anoma.hex.speech.Signature
import ly.anoma.hex.speech.SpeechPhase
import ly.anoma.hex.speech.SpeechOptions
import ly.anoma.hex.speech.SpeechModel
import ly.anoma.hex.speech.ModelStore
import ly.anoma.hex.speech.SpeechPreferences
import ly.anoma.hex.speech.Spoken
import ly.anoma.hex.speech.keepAwake
import ly.anoma.hex.speech.swipeUnreadableIn
import ly.anoma.hex.speech.typingLayout
import ly.anoma.hex.typing.AdaptiveTouchStore
import ly.anoma.hex.typing.DictionaryPacks
import ly.anoma.hex.typing.FastTaps
import ly.anoma.hex.typing.ExtraWords
import ly.anoma.hex.typing.PersonalDictionary
import ly.anoma.hex.typing.PersonalWords
import ly.anoma.hex.typing.SpatialDecoder
import ly.anoma.hex.typing.TypingModel
import ly.anoma.hex.typing.TypingPreferences

/** The input method: the editor's lifecycle, the views and dictation. Typing lives in [KeyboardEngine]. */
/** Dictation's notes arrive from MicCapture as English sentences: the ones a person sees, in the phone's
 * language (one not listed here shows as it is). */
internal fun Context.speechNote(note: String?) = when (note) {
    "Allow the microphone in Kern" -> getString(R.string.keyboard_hint_microphone)
    "Microphone unavailable. Try again." -> getString(R.string.keyboard_note_microphone)
    "Couldn’t transcribe. Try again." -> getString(R.string.keyboard_note_transcribe)
    "No speech heard" -> getString(R.string.keyboard_note_no_speech)
    MIC_MUTED_NOTE -> getString(R.string.keyboard_note_mic_muted)
    "Speech model unavailable" -> getString(R.string.keyboard_note_model)
    "Stopped at 1 minute" -> getString(R.string.keyboard_note_minute)
    LOW_MEMORY_NOTE -> getString(R.string.keyboard_note_low_memory)
    else -> note
}

class HexKeyboard : InputMethodService() {
    private var view: KeyboardView? = null
    /** Labs › Keyboard › Voice-only mode's bar, in place of the keyboard while the voice subtype is current. */
    private var bar: VoiceBarView? = null
    /** The subtype the system last announced; a fresh bind may announce none, so [subtypeMode] asks the manager. */
    private var currentSubtype: InputMethodSubtype? = null
    /** The bar asked to go back for this dictation: its note won't ask again, and only ✕ forces a retry. */
    private var left = false
    /** Posted after a failed dictation's note, so the note is read before the keyboard comes back. */
    private val pendingLeave = Runnable { leaveVoiceOnly() }
    /** The current subtype's mode, "voice" for Labs › Keyboard › Voice-only mode's subtype. */
    private fun subtypeMode(): String? {
        val manager = getSystemService(InputMethodManager::class.java).currentInputMethodSubtype
        if (manager != null) currentSubtype = manager
        return (manager ?: currentSubtype)?.mode
    }
    /** The bar's mode, asked only while the lab is on: with it off the system query never runs. */
    private fun voiceOnly(subtype: InputMethodSubtype? = null) =
        feedback.voiceOnly && VoiceOnly.shows(true, subtype?.mode ?: subtypeMode())
    /** Labs › Keyboard › Voice bar from the Hex menu: the menu's Voice only collapsed the keys for this showing. */
    private var collapsed = false
    /** What the input view should be: null for the keys, false for the voice subtype's bar, true for the collapsed bar.
     * The voice subtype's bar wins, and a password field always gets its keys. */
    private fun barKind(subtype: InputMethodSubtype? = null): Boolean? = when {
        inField && engine.secure -> null
        voiceOnly(subtype) -> false
        VoiceOnly.collapses(feedback.voiceBarFromMenu, collapsed, engine.secure) -> true
        else -> null
    }
    /** Whether a new showing starts as the collapsed bar (Labs › Keyboard › Open as the voice bar). */
    private fun opensCollapsed() = VoiceOnly.opensCollapsed(feedback.voiceBarFromMenu, feedback.voiceBarFirst)
    private lateinit var capture: MicCapture
    /** The field dictations are spoken in, so a text only ever goes back into its own. */
    private val field = DictationField()
    internal val studio by lazy { StudioActions(this) }
    internal val preferences by lazy { SpeechPreferences(this) }
    /** Labs › Learn from my fixes: the word pairs, their counts and when each was last made, and the
     * tracker's reports. */
    private val fixes by lazy { DictationFixStore(this) }
    internal var nextEnglish: Boolean? = null
    /** The options the dictation in flight started with: its language decides mid-sentence case. */
    internal val feedback by lazy { TypingPreferences(this) }
    /** The layout the keys draw: the pinned one, unless it is العربية's while Labs › Keyboard › Arabic layout is off
     * (it stays pinned, so turning the lab back on restores it), else the dictation language's own, else English's. */
    internal val layoutLanguage get() = KeyDesign.current?.language ?: feedback.layout?.takeIf { !it.labs || feedback.arabicLayout }
        ?: preferences.spoken.layout ?: Spoken.English
    /** The keys' typing model, or none when the layout is only English's stand-in for a dictation language
     * without one: English keys and accents, but no English next words or autocorrections for its text. A pinned
     * العربية reads like Русский: no model of its own, and nothing English in its place. */
    internal val typingLanguage: String? get() {
        val design = KeyDesign.current
        if (design != null) return design.language.layoutCode.takeIf { design.supportsTyping }
        return typingLayout(feedback.layout?.takeIf { !it.labs || feedback.arabicLayout }, preferences.spoken)?.layoutCode
    }
    // The active profile's private dictionary is loaded off the main thread.
    private val words = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, LinkedBlockingQueue(),
        { Thread(it, "Hex personal words") }, ThreadPoolExecutor.DiscardPolicy())
    private val dictionaryChanged = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        engine.personalWordsChanged(TypingProfile.from(key))
    }
    private val dictionaryPackChanged = SharedPreferences.OnSharedPreferenceChangeListener { _, language ->
        val secondaryChanged = ExtraWords.dictionaryPackChanged(this, language)
        if (engine.swiping && (language == null || language == typingLanguage)) view?.cancelGestures()
        engine.dictionaryPackChanged(language, reload = inField && isInputViewShown && view != null)
        if (secondaryChanged) engine.secondaryWordsChanged()
    }
    internal val engine by lazy {
        KeyboardEngine(InputConnectionTarget(this), feedback, { layoutLanguage }, { typingLanguage },
            { language -> TypingModel.forKeyboard(applicationContext, language)?.let(::SpatialDecoder) },
            readProfilePersonal = { model, profile -> PersonalWords.read(this, model, profile.name) },
            completionLanguage = { KeyDesign.current?.language?.layoutCode ?: feedback.layout?.takeIf { !it.labs || feedback.arabicLayout }?.layoutCode ?: preferences.spoken.code },
            background = words,
            emoji = EmojiWords(assets, words),
            learned = { if (selection.profile == TypingProfile.Chat && preferences.learnFixes) fixes.record(it) },
            adaptiveTouch = { if (feedback.adaptiveTouch) AdaptiveTouchStore.get(this) else null },
            fastTaps = { if (feedback.fastTaps) FastTaps(feedback.fastTapsGain) { feedback.fastTapsGain = it } else null },
            swipeUnavailable = ::swipeUnavailable,
            learnWord = ::learnWord)
    }
    /** Labs › Keyboard › Emoji search's index, read the first time a search opens. */
    internal val emojiSearchIndex by lazy { EmojiSearchIndex(assets, words) }
    private val themeChanged = SharedPreferences.OnSharedPreferenceChangeListener { _, profile ->
        if (profile == Profiles.active && isInputViewShown) recolor()
    }
    private val typingChanged = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == TypingPreferences.SUGGEST_SWEAR_WORDS) engine.swearWordsChanged()
        if (key == TypingPreferences.KEY_COLORS || key == TypingPreferences.KEY_COLOR ||
            key == TypingPreferences.APP_FONT || key == TypingPreferences.ICONS) recolor()
        if (key == TypingPreferences.NUMBER_ROW) engine.numberRowChanged()
        if (key == TypingPreferences.SWIFTKEY_LAYOUT) engine.swiftKeyLayoutChanged()
        if (key == TypingPreferences.COMPACT_GERMAN) engine.compactGermanChanged()
        if (key == TypingPreferences.HUNGARIAN_QWERTY) engine.hungarianQwertyChanged()
        // Labs › Keyboard › Arabic layout: turning it on or off draws العربية's keys, or the layout it falls back to.
        if (key == TypingPreferences.ARABIC_LAYOUT) engine.configureTyping()
        if (key == TypingPreferences.LOCAL_CURRENCY) engine.localCurrencyChanged()
        if (key == TypingPreferences.EMOJI_SUGGESTIONS) engine.emojiSuggestionsChanged()
        if (key == TypingPreferences.KEYBOARD_TOOLS) engine.keyboardToolsChanged()
        if (key == TypingPreferences.TOOLS_BETWEEN_WORDS) engine.keyboardToolsChanged()
        if (key == TypingPreferences.VOICE_ONLY) modeChanged()
        if (key == TypingPreferences.VOICE_BAR_FROM_MENU || key == TypingPreferences.VOICE_BAR_FIRST) {
            collapsed = opensCollapsed(); modeChanged(keepDictation = true)
        }
        if (key == TypingPreferences.PASSWORD_MANAGER_SUGGESTIONS) clearInline()
        if (key == TypingPreferences.HEIGHT || key == TypingPreferences.CUSTOM_HEIGHT ||
            key == TypingPreferences.CUSTOM_HEIGHT_PERCENT) resize()
        if (key == TypingPreferences.ADAPTIVE_TOUCH) engine.adaptiveTouchChanged()
        if (key == TypingPreferences.FAST_TAPS) engine.fastTapsChanged()
        if (key == TypingPreferences.FAST_TAPS_GAIN) engine.fastTapsGainChanged(feedback.fastTapsGain)
        if (key == TypingPreferences.LETTER_SPACES) engine.letterSpacesChanged()
        if (key == TypingPreferences.SHIFTED_WORDS) engine.shiftedWordsChanged()
        if (key == TypingPreferences.HEX_KEY_LEFT) view?.hexKeySideChanged()
        if (key == TypingPreferences.VOICE_BUTTON) view?.toolsChanged()
        if (key == TypingPreferences.PROFILE_CORRECTION + selection.profile.name && inField) applyFieldProfile(selection)
        if (key == TypingPreferences.AUTOCORRECT && inField && selection.profile == TypingProfile.Chat) applyFieldProfile(selection)
        if (key == TypingPreferences.CLIPBOARD_HISTORY) {
            if (feedback.clipboardHistory) ClipboardHistory.begin(this) else ClipboardHistory.deleteAll(this)
            if (!feedback.clipboardHistory) view?.closeMenu()
            watchClipboard()
        }
        if (key == TypingPreferences.OFFER_COPIED || key == TypingPreferences.CLIPBOARD_HISTORY) view?.toolsChanged()
    }
    private val clipboard by lazy { getSystemService(ClipboardManager::class.java) }
    private var viewing = false
    /** Labs › Keyboard › Hardware keyboard: the view built is the strip without keys (or would be if it were built). */
    private var compactShown = false
    /** The keys Hex took in [onKeyDown], so their lift goes with them. */
    private val taken = HashSet<Int>()
    private fun watchClipboard() {
        if (clipboardHistoryAllowed && !watchingHistory) {
            ClipboardHistory.profileChanged()
            watchingHistory = clipboardAccess { clipboard?.addPrimaryClipChangedListener(clipCopied) } != null
        } else if (!clipboardHistoryAllowed && watchingHistory) {
            watchingHistory = false
            clipboardAccess { clipboard?.removePrimaryClipChangedListener(clipCopied) }
        }
        engine.clipboardChanged()
    }
    // A denied clipboard read does not prevent the editor from handling its standard Paste action.
    internal fun canPasteClipboard(): Boolean = viewing && inField && bar == null && currentInputConnection != null
    internal fun hasClipboard(): Boolean = canPasteClipboard()
    internal val clipboardPreviewAllowed get() = viewing && inField && bar == null &&
        allowsClipboardPreview(fieldTyping.secure, fieldTyping.learns, selection.shielded)
    internal val clipboardHistoryAllowed get() = feedback.clipboardHistory && clipboardPreviewAllowed

    internal fun freshClipboardCopy(): CopiedText? {
        if (!clipboardHistoryAllowed) return null
        val current = clipboard?.readableDescription()?.takeIf { it.canPreviewText() } ?: return null
        if (ClipboardRules.own { current.extras?.getBoolean(it) == true }) return null
        return ClipboardHistory.fresh(this, current.timestamp)
    }

    internal fun pasteJustCopied(item: CopiedText) {
        if (!feedback.offerCopied || !feedback.keyboardTools || freshClipboardCopy() != item) return
        ClipboardHistory.offered(item.copiedAt)
        pasteCopied(item.text)
    }

    internal val previewAllowed get() = !engine.secure

    private var inField = false
    private var watchingHistory = false
    private val clipCopied = ClipboardManager.OnPrimaryClipChangedListener {
        if (watchingHistory && clipboardHistoryAllowed) {
            clipboard?.let { ClipboardHistory.copied(this, it) }
            // Even a rejected or unavailable clip replaces the previous quick-paste preview.
            if (feedback.offerCopied) view?.toolsChanged()
        }
    }
    // Expired texts leave the file when they expire, not when someone next looks: a timer for the earliest expiry while
    // this process lives (none while nothing unpinned is kept), and a purge as the keyboard starts and each time it
    // shows. The timer counts only while the phone is awake and never sees a clock moved on, so the screen coming on and
    // a clock change purge too, listened for only while a text waits to expire. No alarm, no permission, nothing that
    // keeps Hex running; if Android has stopped Hex, the next start purges.
    private val expiry = Handler(Looper.getMainLooper())
    private val expire = Runnable { expireClips() }
    private val wakeOrClock = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = expireClips()
    }
    private var awaitingExpiry = false
    private fun expireClips() {
        expiry.removeCallbacks(expire)
        val next = if (feedback.clipboardHistory) ClipboardHistory.purge(this) else null
        if (next != null) expiry.postDelayed(expire, (next - System.currentTimeMillis()).coerceAtLeast(0))
        awaitExpiry(next != null)
        // Labs › Keyboard › Offer what I just copied: a new copy, or one gone, shows in an open strip at once.
        if (feedback.offerCopied) view?.toolsChanged()
    }
    private fun awaitExpiry(await: Boolean) {
        if (await == awaitingExpiry) return
        awaitingExpiry = await
        if (!await) return unregisterReceiver(wakeOrClock)
        val filter = IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_TIME_CHANGED) }
        // Registered directly, not through ContextCompat: before Android 13 that needs the
        // DYNAMIC_RECEIVER_NOT_EXPORTED permission the manifest removes, and throws without it. Both actions are
        // protected system broadcasts, so no other app can send them on Android 12 either.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) registerReceiver(wakeOrClock, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(wakeOrClock, filter)
    }
    /** Kept text is available only while clipboard history is allowed in the active editor. */
    internal fun pasteCopied(text: String) {
        if (!clipboardHistoryAllowed) return
        if (currentInputConnection?.commitText(text, 1) == true) engine.pasted()
    }

    override fun onCreate() {
        setTheme(R.style.HexIme)
        super.onCreate()
        getSharedPreferences(StudioTheme.PREFS, MODE_PRIVATE).registerOnSharedPreferenceChangeListener(themeChanged)
        getSharedPreferences("typing", MODE_PRIVATE).registerOnSharedPreferenceChangeListener(typingChanged)
        PersonalDictionary.preferences(this).registerOnSharedPreferenceChangeListener(dictionaryChanged)
        getSharedPreferences(DictionaryPacks.PREFS, MODE_PRIVATE).registerOnSharedPreferenceChangeListener(dictionaryPackChanged)
        KeyDesign.prepare(this)
        ExtraWords.prepare(this)
        capture = MicCapture(applicationContext, LocalSpeech(applicationContext), DictationPlace.Keyboard, update = ::showStatus, meter = ::showLevel,
            insert = ::commitSpeech, preview = { view?.draft(if (engine.secure) null else it) })
        // The lab off is the keyboard it always was: never touch the system's subtype list for it.
        if (feedback.voiceOnly) VoiceOnly.setEnabled(this, true)
        collapsed = opensCollapsed()
        if (feedback.clipboardHistory) ClipboardHistory.profileChanged()
        ClipboardHistory.changed = { expiry.post(expire) }
        expireClips()
    }
    override fun onEvaluateFullscreenMode() = false
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        matchNavigationBar()
        // A keyboard attached or folded away, or Android's "Show on-screen keyboard" changed: the strip or the keys.
        val current = view ?: return
        if (compactShown != hardwareStrip() || !current.colored(feedback.drawnKeyColor) ||
            current.paints.systemColorsChanged(this)) rebuildView()
    }

    /** The strip and the keys swapped while the same field stays open ([KeyboardView] built again at once). */
    private fun rebuildView() {
        val old = view ?: return
        old.cancelGestures(); old.reset()
        setInputView(inputView())
        if (!isInputViewShown) return
        engine.configureTyping(keepWord = true); view?.status(capture.phase, idleHint())
        viewing = true; watchClipboard()
    }

    /** HexIme's navigation bar colour and icon tint reach the window once, in the light or dark mode it was made in;
     * the keys follow a later switch, so the bar under them (Android's back and switcher) is set again to match. */
    private fun matchNavigationBar(background: Int = view?.paints?.background ?: bar?.surfaceColor ?: getColor(R.color.keyboard)) {
        val w = window?.window ?: return
        @Suppress("DEPRECATION") // Still the colour Android draws under the IME's back and switcher buttons.
        w.navigationBarColor = background
        val light = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        w.insetsController?.setSystemBarsAppearance(if (studioInk(background) == android.graphics.Color.BLACK) light else 0, light)
    }
    override fun onCreateInputView(): View = inputView()

    /** Labs › Keyboard › Hardware keyboard: Android hides the whole input view (mic and strip included) while a
     * physical keyboard is attached, so Hex answers with its strip instead. Any other case is Android's to decide. */
    override fun onEvaluateInputViewShown(): Boolean = hardwareStrip() || super.onEvaluateInputViewShown()

    /** The same for Android's own second check: without it the keys stay hidden even when the input view says it
     * wants to show (the "Show on-screen keyboard" setting is off while a keyboard is attached). */
    override fun onShowInputRequested(flags: Int, configChange: Boolean): Boolean =
        hardwareStrip() || super.onShowInputRequested(flags, configChange)

    /** Whether the showing is Labs › Keyboard › Hardware keyboard's strip: the lab is on, a Bluetooth or USB keyboard
     * is attached, and the person has not asked Android to keep the on-screen keyboard up with it. The voice bar,
     * whose showing is explicit, is never replaced. */
    internal fun hardwareStrip(): Boolean = barKind() == null && HardwareKeyboard.strip(feedback.hardwareKeyboard,
        resources.configuration.keyboard, resources.configuration.hardKeyboardHidden, showImeWithHardKeyboard())

    /** Android's "Show on-screen keyboard" while a physical keyboard is attached: on, the keys are the person's own
     * choice and Hex only reads what is typed. Some makers keep this in their own settings; a read that fails is the
     * off Hex needs. */
    private fun showImeWithHardKeyboard(): Boolean = try {
        // Settings.Secure.SHOW_IME_WITH_HARD_KEYBOARD, which the public SDK doesn't expose.
        Settings.Secure.getInt(contentResolver, "show_ime_with_hard_keyboard", 0) == 1
    } catch (_: RuntimeException) {
        false
    }

    /** The bar for the voice subtype with the lab on, or the collapsed bar, else the full keyboard. */
    private fun inputView(): View {
        bar?.removeCallbacks(pendingLeave)
        val kind = barKind()
        if (kind != null) {
            view = null; engine.surface = null
            val paints = KeyPaints(this, feedback.drawnKeyColor)
            matchNavigationBar(paints.strip)
            return VoiceBarView(this, ::tapVoice, ::cancelVoiceOnly, collapsed = kind, paints = paints)
                .also { bar = it; left = false }
        }
        bar = null
        val compact = hardwareStrip()
        compactShown = compact
        return KeyboardView(this, this, compact).also {
            it.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = Unit
                override fun onViewDetachedFromWindow(v: View) {
                    studio.cancelPreview()
                    viewing = false
                    watchClipboard()
                }
            })
            matchNavigationBar(it.paints.background)
            view = it; engine.surface = it
        }
    }

    /** The voice subtype, or its lab, changed under a shown or remembered view: swap it and start dictation.
     * [keepDictation]: collapsing or expanding the keys in the same field, so a dictation going on carries over. */
    private fun modeChanged(subtype: InputMethodSubtype? = null, keepDictation: Boolean = false) {
        // The voice subtype's bar takes over: coming back to Hex's keyboard subtype shows the keys, not the collapsed bar.
        if (voiceOnly(subtype)) collapsed = false
        if (barKind(subtype) == bar?.collapsed) return
        if (view == null && bar == null) return // Nothing shown yet: onCreateInputView picks the mode.
        // Neither mode inherits a dictation started in the other, except the keys and their collapsed bar.
        if (!keepDictation) { studio.cancelVoiceEdit(); capture.cancel() } else { view?.cancelGestures(); view?.reset() }
        setInputView(inputView())
        if (!isInputViewShown) return
        val voice = bar
        if (voice != null) {
            if (voice.collapsed) { voice.status(capture.phase, barText(capture.phase)); viewing = true; watchClipboard() }
            else beginVoice()
        } else {
            // The swapped-in keyboard is shown for the first time: give it what onStartInputView would. Back from the
            // collapsed bar in the same field, a word half-typed before Voice only keeps its suggestions.
            ExtraWords.prepare(this)
            engine.configureTyping(keepWord = keepDictation)
            view?.status(capture.phase, idleHint())
            viewing = true
            watchClipboard()
            // Only Show keyboard (or the lab going off) offers a dictation waiting from the collapsed bar; the voice
            // subtype coming back to the keys stays as it was.
            if (keepDictation) offerKept()
        }
    }
    override fun onCurrentInputMethodSubtypeChanged(newSubtype: InputMethodSubtype) {
        super.onCurrentInputMethodSubtypeChanged(newSubtype)
        currentSubtype = newSubtype
        modeChanged(newSubtype)
    }
    /** Labs › Keyboard › Key colors changed (tried in Hex's own settings, the keyboard may be showing): the keys are
     * built again in the new colours, at once unless a dictation is running; then the next showing has them. */
    private fun recolor() {
        val old = view ?: return
        if (old.colored(feedback.drawnKeyColor) || capture.phase != SpeechPhase.Idle) return
        rebuildView()
    }

    /** The field's type as Hex last started in it: an app can change it in place (restarting the same box). */
    private var fieldType = 0 to 0
    private var fieldPackage: String? = null
    private var fieldId = 0
    private var fieldName: String? = null
    private var typeChanged = false
    private var fieldTyping = FieldTyping.of(0, 0)
    private var selection = ProfileSelection.Default
    private var manualProfile: TypingProfile? = null
    private var manualShield = false
    @Volatile private var fieldGeneration = 0

    private fun resolveField(): ProfileSelection = ProfileSelection.resolve(fieldTyping, manualShield, manualProfile,
        fieldTyping.profileField?.let(feedback::fieldProfile), fieldPackage?.let(feedback::appProfile))

    private fun publishProfile(next: ProfileSelection) {
        val changed = next.profile != selection.profile
        selection = next
        Profiles.show(next)
        if (changed) ClipboardHistory.profileChanged()
    }

    private fun applyFieldProfile(next: ProfileSelection) {
        fieldGeneration++
        ExtraWords.clearContext()
        publishProfile(next)
        studio.reset()
        capture.cancel()
        spokenProfiles.clear()
        dropKept()
        clearInline()
        nextEnglish = null
        view?.cancelGestures()
        engine.profileChanged(next.profile)
        view?.notice(null); view?.reset()
        recolor()
        if (next.shielded) {
            collapsed = false
            if (bar != null) modeChanged(keepDictation = true)
        }
        view?.status(capture.phase, idleHint())
        watchClipboard()
        view?.toolsChanged()
    }

    internal fun canChooseProfile() = inField && !fieldTyping.secure && fieldTyping.learns
    internal fun toggleFieldShield() {
        if (!canChooseProfile()) return
        if (selection.shielded) {
            manualShield = false
            if (resolveField().shielded) manualProfile = TypingProfile.Chat
        } else manualShield = true
        applyFieldProfile(resolveField())
    }

    internal fun cycleFieldProfile() {
        if (!canChooseProfile()) return
        val profiles = TypingProfile.entries
        manualProfile = profiles[(selection.profile.ordinal + 1) % profiles.size]
        manualShield = false
        applyFieldProfile(resolveField())
    }

    internal fun assignFieldProfile(): String? {
        val app = fieldPackage?.takeIf { it.isNotBlank() } ?: return null
        if (!canChooseProfile() || manualShield) return null
        feedback.setAppProfile(app, selection.profile)
        publishProfile(resolveField())
        return app
    }

    override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        val updatedType = attribute.inputType to attribute.imeOptions
        typeChanged = restarting && fieldType != updatedType
        // Virtual editors can reuse every EditorInfo field when focus moves. Only carry an override
        // across a restart when a real editor ID identifies the field.
        val sameEditor = restarting && inField && !typeChanged && attribute.packageName == fieldPackage &&
            attribute.fieldId > 0 && attribute.fieldId == fieldId && attribute.fieldName == fieldName &&
            attribute.initialSelStart == engine.selectionStart && attribute.initialSelEnd == engine.selectionEnd &&
            fieldTyping.learns && !fieldTyping.secure
        fieldType = updatedType
        fieldPackage = attribute.packageName
        fieldId = attribute.fieldId
        fieldName = attribute.fieldName
        fieldTyping = FieldTyping.of(attribute.inputType, attribute.imeOptions)
        if (!sameEditor) {
            fieldGeneration++
            if (feedback.clipboardHistory) ClipboardHistory.profileChanged()
            ExtraWords.clearContext()
            nextEnglish = null
            manualProfile = null
            manualShield = false
            publishProfile(resolveField())
            studio.reset()
            field.started(attribute.packageName)
            if (selection.shielded || voiceEditField != null) {
                capture.cancel()
                spokenProfiles.clear()
            } else capture.leave()
            if (selection.shielded) dropKept()
            if (kept?.profile != selection.profile) dropKept()
            clearInline()
            view?.notice(null)
        }
        engine.startInput(attribute, keepState = sameEditor && capture.phase != SpeechPhase.Idle, profile = selection.profile)
        inField = true
        if (!sameEditor) {
            view?.cancelGestures()
            view?.closeMenu(configure = false)
            view?.closeEmoji()
        }
        watchClipboard()
    }
    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        matchNavigationBar()
        expireClips()
        // A subtype or lab change may have arrived while no view existed: it shows the right one.
        if (voiceOnly()) collapsed = false
        val kind = barKind()
        if (kind != bar?.collapsed || (kind == null && view == null)) setInputView(inputView())
        bar?.takeIf { it.collapsed }?.let {
            // The collapsed bar stays idle in a new field until its Hex key is tapped.
            it.status(capture.phase, barText(capture.phase))
            viewing = true; watchClipboard()
            return
        }
        if (bar != null) {
            // A restart after the bar asked to leave (text inserted, or Android's picker standing in for a
            // switch) keeps it idle instead of recording the same field again.
            if (VoiceOnly.startsOnShow(restarting, left)) beginVoice()
            else bar?.status(SpeechPhase.Idle, getString(R.string.voice_only_hint))
            viewing = true
            return
        }
        // Settings › Keyboard › Height or Labs › Keyboard › Key colors changed while a dictation ran: the new keys
        // now, before they show. Labs › Keyboard › Hardware keyboard's lab may have changed too: the strip or the keys.
        if (view?.sized(feedback.heightShare) == false || view?.colored(feedback.drawnKeyColor) == false ||
            (view != null && view?.compact != hardwareStrip())) setInputView(inputView())
        view?.cancelGestures()
        // Another type in the same box: back to its keys, as a new field opens (configureTyping draws them).
        if (typeChanged) view?.closeMenu(configure = false)
        ExtraWords.prepare(this)
        engine.configureTyping()
        view?.status(capture.phase, idleHint())
        if (BuildConfig.DIAGNOSTICS && !engine.secure) Diagnostics.keyboardShown(this, info.packageName, false, fieldNotice())
        viewing = true
        watchClipboard()
        offerKept()
    }

    private fun fieldNotice(): (StripNotice?) -> Unit {
        val generation = fieldGeneration
        return { notice ->
            if (generation == fieldGeneration && inField && !engine.secure) view?.notice(notice)
        }
    }
    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
                                   candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        engine.updateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd)
        if (viewing && inField && fieldTyping.words && !fieldTyping.exact && !engine.secure && feedback.calculatorHints &&
            (newSelStart != oldSelStart || newSelEnd != oldSelEnd)) studio.offerCalculation()
    }

    // Android 11's inline autofill suggestions (Labs › Keyboard › Password manager suggestions): the
    // service builds the chips and fills the field when one is tapped; Hex asks for them and lays
    // them out, and never reads one. Off, no request is made, so the system's own autofill dropdown
    // is exactly as before.
    /** A response's inflation still running when the strip moves on is dropped, not shown late. */
    private var inlineGeneration = 0
    /** The strip's inline chips go: a new field, the keyboard hiding, or the lab turning off. */
    private fun clearInline() {
        inlineGeneration++
        view?.inlineSuggestions(emptyList(), emptyList())
    }
    override fun onCreateInlineSuggestionsRequest(uiExtras: Bundle): InlineSuggestionsRequest? {
        // The voice-only bar has no strip to show chips in: asking would put Android in inline mode
        // where nothing shows them, so the system's own autofill UI would never appear either.
        if (engine.secure || !feedback.passwordManagerSuggestions || barKind() != null) return null
        val density = resources.displayMetrics.density
        val strip = (if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
            KeyboardMetrics.STRIP_LANDSCAPE else KeyboardMetrics.STRIP) * density
        val height = InlineAutofill.chipHeight(strip.roundToInt(), density)
        val widths = InlineAutofill.chipWidths(density)
        // Password managers draw their own chip only when the style bundle carries the androidx
        // UiVersions they know; its text follows the strip's. The chip's background is set too,
        // tinted with the key colour: left out, the service draws its own white pill, and the
        // strip's light dark-mode text on it was unreadable (#2888).
        val chip = ViewStyle.Builder().setBackground(
            Icon.createWithResource(this, R.drawable.autofill_chip).setTint(getColor(R.color.key)))
            .build()
        val style = InlineSuggestionUi.newStyleBuilder()
            .setChipStyle(chip)
            .setTitleStyle(TextViewStyle.Builder().setTextColor(getColor(R.color.ink))
                .setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f).build())
            .setSubtitleStyle(TextViewStyle.Builder().setTextColor(getColor(R.color.quiet))
                .setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f).build())
            .build()
        val spec = InlinePresentationSpec.Builder(Size(widths.first, height), Size(widths.last, height))
            .setStyle(UiVersions.newStylesBuilder().addStyle(style).build())
            .build()
        return InlineSuggestionsRequest.Builder(listOf(spec))
            .setMaxSuggestionCount(InlineAutofill.MAX)
            .build()
    }
    /** The service's answer. A tap lets Android fill the field; Hex never reads a login, a code or
     * a card. The unpinned chips fill the scrolling row and the pinned ones sit at its edge. */
    override fun onInlineSuggestionsResponse(response: InlineSuggestionsResponse): Boolean {
        if (engine.secure || !feedback.passwordManagerSuggestions || barKind() != null) return false
        val strip = view ?: return false
        val suggestions = response.inlineSuggestions
        val split = InlineAutofill.split(suggestions.map { it.info.isPinned })
        // A new answer replaces the old row at once, then each chip appears as its inflation
        // lands: one that never does cannot keep stale chips up or hold back the rest.
        val generation = ++inlineGeneration
        strip.inlineSuggestions(emptyList(), emptyList())
        if (suggestions.isEmpty()) return true
        val views = arrayOfNulls<View>(suggestions.size)
        for (index in suggestions.indices) {
            val suggestion = suggestions[index]
            suggestion.inflate(this, Size(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT), mainExecutor) { content ->
                if (generation != inlineGeneration || view !== strip || engine.secure) return@inflate
                views[index] = content
                strip.inlineSuggestions(
                    split.unpinned.mapNotNull { views[it] }, split.pinned.mapNotNull { views[it] })
            }
        }
        return true
    }

    /** User-requested Paste: only ask the editor to perform the standard action. */
    internal fun pasteClipboard(): Boolean {
        if (!canPasteClipboard()) return false
        val dispatched = clipboardAccess { currentInputConnection?.performContextMenuAction(android.R.id.paste) } == true
        if (dispatched) engine.pasted()
        return dispatched
    }
    /** The strip's Settings tool: Hex opens on its Keyboard page, not Home. */
    internal fun openKeyboardSettings() = startActivity(Intent(this, MainActivity::class.java)
        .putExtra(MainActivity.EXTRA_PAGE, MainActivity.PAGE_KEYBOARD)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))

    /** Settings › Keyboard › Height or Labs › Keyboard › Custom height changed: the keys are built again at the new size, at once unless a
     * dictation is running (its bar stays until it ends; the next time the keyboard opens has them). */
    private fun resize() {
        val old = view ?: return
        if (old.sized(feedback.heightShare) || capture.phase != SpeechPhase.Idle) return
        old.cancelGestures(); old.reset()
        setInputView(inputView())
        if (isInputViewShown) { engine.configureTyping(keepWord = true); view?.status(capture.phase, idleHint()) }
    }

    internal fun nextIme() {
        studio.cancelVoiceEdit()
        capture.cancel()
        if (!switchToNextInputMethod(false)) getSystemService(InputMethodManager::class.java).showInputMethodPicker()
    }
    private fun idleHint(): String {
        if (engine.secure && !fieldTyping.secure) return "Shield on · Dictation off"
        if (!!engine.secure) return "Keyboard tools and profiles"
        return getString(when {
            engine.secure -> R.string.keyboard_hint_password
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED -> R.string.keyboard_hint_microphone
            compactShown -> R.string.keyboard_hint_hardware
            else -> R.string.keyboard_hint_hold
        })
    }
    /** A spelling kept explicitly joins only the active profile's local dictionary. */
    private fun learnWord(word: String, language: String) {
        if (!inField || !engine.learnsTyping) return
        val token = PersonalDictionary.learnToken() ?: return
        val generation = fieldGeneration
        words.execute {
            if (generation != fieldGeneration || !PersonalDictionary.add(this, word, language, token)) return@execute
            main.post {
                if (generation != fieldGeneration || engine.secure || !PersonalDictionary.valid(token)) return@post
                val strip = view ?: return@post
                if (strip.shownNotice != null) return@post
                val note = StripNotice(getString(R.string.keyboard_note_learned, word), getString(R.string.keyboard_note_dismiss),
                    tap = { words.execute {
                        if (generation == fieldGeneration) PersonalDictionary.removeLearned(this, word, language, token)
                    } }, dismiss = {})
                strip.notice(note)
                main.postDelayed({ if (view?.shownNotice === note) view?.notice(null) }, LEARNED_NOTICE_MS)
            }
        }
    }
    /** A swipe in a dictation language without a typing model types nothing: the strip names the language until typing
     * starts, a tap or its ✕ (in place of Hex Preview's update line, which comes back in the next field). */
    private fun swipeUnavailable() {
        val language = swipeUnreadableIn(feedback.layout, preferences.spoken) ?: layoutLanguage.label
        view?.notice(StripNotice(getString(R.string.keyboard_note_swipe, language), getString(R.string.keyboard_note_dismiss),
            tap = {}, dismiss = {}))
    }
    internal fun beginSpeech(): Boolean {
        if (!inField || voiceEditField != null || engine.secure || currentInputConnection == null || !capture.canStart)
            return false
        if (!ModelStore.hasVoice(this)) {
            startActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_PAGE, ly.anoma.hex.PACKS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
            return false
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            startActivity(Intent(this, ly.anoma.hex.VoicePermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            view?.status(capture.phase, idleHint())
            return false
        }
        startSpeech()
        return true
    }
    /** A command must not consume a transcription from a recording already in progress. */
    internal fun studioDictate(): Boolean {
        if (capture.phase != SpeechPhase.Idle || !beginSpeech()) return false
        voiceEditField = field.current
        return true
    }

    private val spokenProfiles = LinkedHashMap<Int, TypingProfile>()
    private var voiceEditField: Int? = null
    private fun startSpeech() {
        ExtraWords.clearContext()
        spokenProfiles[field.current] = selection.profile
        if (spokenProfiles.size > 16) spokenProfiles.remove(spokenProfiles.keys.first())
        engine.clearForDictation()
        val options = preferences.options(nextEnglish, studio = true)
        // Legacy learned fixes belong to Chat. Other profiles must not use their stored text.
        val safe = if (studio.commandPending) {
            SpeechOptions(ly.anoma.hex.speech.Style.Verbatim, options.spoken, clean = false, translate = false,
                endWithPeriod = false, fastEnglish = options.fastEnglish, candidates = options.candidates)
        } else if (selection.profile == TypingProfile.Chat || !options.learnFixes) options else {
            val terms = if (preferences.customVocabulary && !options.studioTranslation) preferences.vocabularyTerms else emptyList()
            options.copy(fixes = emptyList(), learnFixes = false, hints = emptyList(), vocabulary = terms)
        }
        capture.start(safe, field.current)
        nextEnglish = null
    }

    internal fun toggleSpeech() = when (capture.phase) {
        // A dictation may start while the one before still transcribes; texts go in in order.
        SpeechPhase.Idle, SpeechPhase.Transcribing -> { beginSpeech(); Unit }
        SpeechPhase.Opening, SpeechPhase.Listening -> finishSpeech()
    }
    internal fun finishSpeech() {
        if (capture.phase == SpeechPhase.Listening || capture.phase == SpeechPhase.Opening) capture.finish()
    }
    internal fun cancelSpeech() { studio.cancelVoiceEdit(); capture.cancelLatest() }

    /** The bar records as it appears, with [beginSpeech]'s guards: a field or microphone that can't dictate
     * says why in the bar, which keeps its ✕ to go back. */
    private fun beginVoice() {
        val voice = bar ?: return
        voice.removeCallbacks(pendingLeave)
        left = false
        val blocked = when {
            engine.secure -> idleHint()
            currentInputConnection == null -> getString(R.string.voice_only_unavailable)
            !capture.canStart -> getString(R.string.keyboard_note_microphone)
            !ModelStore.hasVoice(this) -> ly.anoma.hex.speech.NO_VOICE_NOTE
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED ->
                getString(R.string.keyboard_hint_microphone)
            else -> null
        }
        if (blocked != null) { voice.status(SpeechPhase.Idle, blocked); return }
        startSpeech()
    }
    /** The bar's ✓: finish the dictation, or start one again after a blocked or failed start. */
    private fun tapVoice() {
        if (bar == null) return
        when (capture.phase) {
            SpeechPhase.Idle -> beginVoice()
            SpeechPhase.Opening, SpeechPhase.Listening -> finishSpeech()
            SpeechPhase.Transcribing -> Unit
        }
    }
    /** Labs › Keyboard › Voice bar from the Hex menu: the menu's Voice only collapses the keys into the bar in this
     * field; the text, the cursor and the field stay, as does a dictation still transcribing. */
    internal fun collapseKeys() {
        if (!feedback.voiceBarFromMenu || engine.secure) return
        collapsed = true
        modeChanged(keepDictation = true)
    }
    /** The collapsed bar's Show keyboard: the keys again in the same field. A recording finishes as with ✓, so what
     * was said still goes in. */
    private fun expandKeys() {
        finishSpeech()
        collapsed = false
        modeChanged(keepDictation = true)
    }
    /** The bar's ✕: always leaves, even when an automatic leave only opened Android's picker. The collapsed bar's
     * first key is Show keyboard instead. */
    private fun cancelVoiceOnly() {
        if (bar?.collapsed == true) { expandKeys(); return }
        cancelSpeech()
        left = false
        leaveVoiceOnly()
    }
    /** The bar is done: back to the keyboard that opened it, or Android's picker when there is none. A picker
     * is not a leave (Hex is still up), so only ✕ asks again; its note never does. */
    private fun leaveVoiceOnly() {
        // The collapsed bar is the full keyboard's own: it stays, idle, for the next dictation.
        if (left || bar == null || bar?.collapsed == true || !isInputViewShown) return
        left = true
        bar?.removeCallbacks(pendingLeave)
        if (!switchToPreviousInputMethod()) getSystemService(InputMethodManager::class.java).showInputMethodPicker()
    }
    private fun showStatus(phase: SpeechPhase, note: String?) {
        // Hands-free dictation can outlast the display timeout; a hidden IME would cancel it.
        window?.window.keepAwake(phase)
        val spoken = speechNote(note)
        if (phase == SpeechPhase.Idle && voiceEditField != null) {
            voiceEditField = null
            studio.cancelVoiceEdit()
        }
        val voice = bar
        if (voice != null) {
            voice.status(phase, spoken ?: barText(phase))
            if (voice.collapsed) return
            // A failed dictation says so for a moment before the keyboard comes back, unless its text
            // already went back: the 1-minute stop inserts and then adds that note.
            if (spoken != null && phase == SpeechPhase.Idle && !left) {
                voice.removeCallbacks(pendingLeave)
                voice.postDelayed(pendingLeave, VOICE_NOTE_MS)
            }
            return
        }
        view?.status(phase, spoken ?: idleHint(), note != null)
    }
    /** The bar's line for [phase] when there is no note. */
    private fun barText(phase: SpeechPhase) = getString(when (phase) {
        SpeechPhase.Opening, SpeechPhase.Listening -> R.string.voice_only_listening
        SpeechPhase.Transcribing -> R.string.keyboard_transcribing
        SpeechPhase.Idle -> when {
            bar?.collapsed != true -> R.string.voice_only_hint
            kept?.let(::offerable) == true -> R.string.voice_bar_kept
            else -> R.string.voice_bar_hint
        }
    })
    private fun showLevel(level: Float) {
        bar?.setLevel(level); view?.setLevel(level)
    }
    /** A dictation's text, for the field it was spoken in ([spokenIn]): typed there even with the keyboard hidden, or
     * dropped when that field is gone. */
    private fun commitSpeech(text: String, heard: String, options: SpeechOptions, spokenIn: Int) {
        val profile = spokenProfiles[spokenIn] ?: return
        if (engine.secure || Profiles.shielded) return
        val voiceEdit = voiceEditField == spokenIn
        if (voiceEdit) voiceEditField = null
        if (field.takes(spokenIn, currentInputConnection != null, engine.secure) && selection.profile == profile) {
            if (voiceEdit && !studio.commandPending) return
            if (!studio.spoken(text, options)) insertSpoken(VoiceEdits.format(this, text, options), heard, options)
        } else if (!voiceEdit) keep(text, heard, options, field.appOf(spokenIn), profile)
        leaveVoiceOnly()
    }
    private fun insertSpoken(text: String, heard: String, options: SpeechOptions) {
        // Read now, so a toggle or text changed while it transcribed applies to this dictation. Hex's own
        // fields, such as Settings' practice box, never get the signature.
        val own = currentInputEditorInfo?.packageName == packageName
        val signed = if (own) null else Signature.append(text, preferences.signatureText, preferences.signature,
            preferences.signatureSameLine)
        engine.insertDictation(signed ?: text, if (options.translate) "en" else options.spoken.code, signed != null,
            heard, options.learnFixes && preferences.learnFixes && !options.translate)
    }

    /** A dictation whose field went away, held in memory only for [KEPT_MS], never written to disk, the clipboard or a
     * log. The strip offers it once, in a field of the same app that isn't a password one; it goes when inserted,
     * dismissed, when that showing ends, or after [KEPT_MS]. Several join in the order they were spoken. */
    private class Kept(val text: String, val heard: String, val options: SpeechOptions, val app: String,
                       val profile: TypingProfile) {
        var offered = false
    }
    private var kept: Kept? = null
    private val main = Handler(Looper.getMainLooper())
    private val forgetKept = Runnable { dropKept() }
    private fun keep(text: String, heard: String, options: SpeechOptions, app: String?, profile: TypingProfile) {
        if (app == null) return
        val earlier = kept?.takeIf { it.app == app && it.profile == profile && !it.offered }
        kept = Kept(earlier?.let { it.text + " " + text } ?: text, earlier?.let { it.heard + " " + heard } ?: heard, options, app, profile)
        main.removeCallbacks(forgetKept)
        main.postDelayed(forgetKept, KEPT_MS)
        offerKept()
    }
    private fun offerable(waiting: Kept) = inField && waiting.profile == selection.profile && !waiting.offered &&
        isInputViewShown && currentInputConnection != null &&
        DictationField.offersKept(waiting.app, currentInputEditorInfo?.packageName, engine.secure)
    private fun offerKept() {
        val waiting = kept ?: return
        if (!offerable(waiting)) return
        // The collapsed bar has no strip: its line says a dictation waits, and Show keyboard offers it there.
        val voice = bar
        if (voice?.collapsed == true) { if (capture.phase == SpeechPhase.Idle) voice.status(SpeechPhase.Idle, barText(SpeechPhase.Idle)); return }
        val strip = view ?: return
        waiting.offered = true
        strip.notice(StripNotice(getString(R.string.keyboard_kept), getString(R.string.keyboard_kept_discard),
            tap = { insertKept(waiting) }, dismiss = { dropKept() }))
    }
    private fun insertKept(waiting: Kept) {
        if (kept !== waiting) return
        dropKept()
        if (inField && waiting.profile == selection.profile && currentInputConnection != null &&
            DictationField.offersKept(waiting.app, currentInputEditorInfo?.packageName, engine.secure))
            insertSpoken(VoiceEdits.format(this, waiting.text, waiting.options), waiting.heard, waiting.options)
    }
    private fun dropKept() {
        val had = kept != null
        kept = null; main.removeCallbacks(forgetKept)
        // The collapsed bar's "dictation waiting" line goes with it.
        val voice = bar
        if (had && voice?.collapsed == true && capture.phase == SpeechPhase.Idle) voice.status(SpeechPhase.Idle, barText(SpeechPhase.Idle))
    }
    /** The keyboard goes away. Hidden with its field still there (an app hiding it, Back), a recording stops as with ✓
     * and its text still goes into that field; with the field gone ([fieldGone]), it stops the same way and its text is
     * kept to offer, never typed into another field. Either way the microphone closes now. A kept dictation the strip
     * already offered goes with this showing. */
    private fun leaveEditor(fieldGone: Boolean) {
        bar?.removeCallbacks(pendingLeave)
        ExtraWords.clearContext()
        if (fieldGone) studio.reset() else studio.clearCalculation()
        viewing = false; watchClipboard()
        taken.clear()
        clearInline(); view?.reset(); view?.cancelGestures(); engine.leave(); nextEnglish = null
        if (fieldGone && voiceEditField != null) capture.cancel()
        else if (fieldGone) capture.leave() else finishSpeech()
        if (kept?.offered == true) { dropKept(); view?.notice(null) }
    }
    // Labs › Keyboard › Emoji search: Back while it is open leaves the search and the panel for the letters, typing into
    // the field again, instead of hiding the keyboard. Android 13 and later deliver Back to the keyboard's window as a
    // back callback, held only while the search is open; Android 12 sends the key.
    private fun leaveEmojiSearch() { view?.closeEmoji(); engine.letters() }
    private val searchBack: Any? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
        android.window.OnBackInvokedCallback { leaveEmojiSearch() } else null
    internal fun emojiSearchOpen(open: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val callback = searchBack as android.window.OnBackInvokedCallback
        val dispatcher = window?.onBackInvokedDispatcher ?: return
        if (open) dispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_OVERLAY, callback)
        else dispatcher.unregisterOnBackInvokedCallback(callback)
    }
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (view?.handleSwitch(keyCode, event) == true) return true
        if (keyCode == KeyEvent.KEYCODE_TAB && event.hasNoModifiers() && studio.nextField()) {
            taken.add(keyCode)
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_BACK && view?.searchingEmoji == true) { event.startTracking(); return true }
        // Labs › Keyboard › Hardware keyboard: Ctrl+Space dictates and, in a field Hex can correct, letters, spaces and
        // marks are typed through its own model; every other key stays the app's. The lab off, no key is looked at.
        if (keysOfHardwareKeyboard()) {
            when (HardwareKeyboard.action(keyCode, event.metaState, event.unicodeChar)) {
                HardwareKeyboard.Action.Dictate -> {
                    if (event.repeatCount == 0) toggleSpeech()
                    taken.add(keyCode); return true
                }
                HardwareKeyboard.Action.Delete -> if (typesHardwareKeys()) {
                    engine.hardwareBackspace()
                    taken.add(keyCode); return true
                }
                HardwareKeyboard.Action.Finish -> engine.hardwareFinish()
                HardwareKeyboard.Action.Type -> if (typesHardwareKeys()) {
                    val char = event.unicodeChar.toChar()
                    val typed = when {
                        char.isLetter() -> engine.hardwareLetter(char.toString())
                        // A quote inside a word joins it, as the keys' own quote does.
                        char == '\'' || char == '"' -> { engine.quote(char); true }
                        else -> { engine.type(char.toString()); true }
                    }
                    if (typed) { taken.add(keyCode); return true }
                }
                HardwareKeyboard.Action.Pass -> Unit
            }
        }
        return super.onKeyDown(keyCode, event)
    }
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (view?.handleSwitch(keyCode, event) == true) return true
        if (keyCode == KeyEvent.KEYCODE_BACK && view?.searchingEmoji == true) {
            if (event.isTracking && !event.isCanceled) leaveEmojiSearch()
            return true
        }
        if (taken.remove(keyCode)) return true
        return super.onKeyUp(keyCode, event)
    }
    /** A physical keyboard is attached and Labs › Keyboard › Hardware keyboard is on: its keys are Hex's to read. */
    private fun keysOfHardwareKeyboard(): Boolean = feedback.hardwareKeyboard &&
        HardwareKeyboard.attached(resources.configuration.keyboard)
    /** Whether Hex types a physical key into the editor itself: a field the model reads words and corrections for, and
     * never under the voice bar, which has no text to type into. */
    private fun typesHardwareKeys() = bar == null && engine.hardwareTyping
    override fun onFinishInputView(finishingInput: Boolean) { leaveEditor(finishingInput); super.onFinishInputView(finishingInput) }
    override fun onFinishInput() {
        field.finished(); fieldPackage = null; fieldId = 0; fieldName = null
        fieldGeneration++
        leaveEditor(fieldGone = true); inField = false
        publishProfile(ProfileSelection.Default)
        super.onFinishInput()
    }
    // The keyboard dismissed: the next showing has its keys again (Labs › Keyboard › Voice bar from the Hex menu), or
    // the bar with Labs › Keyboard › Open as the voice bar on.
    override fun onWindowHidden() { leaveEditor(fieldGone = false); collapsed = opensCollapsed(); super.onWindowHidden() }
    // The speech model is a few hundred MB while loaded; give it back on memory pressure or background/hidden trim
    // (Android 14+ delivers TRIM_MEMORY_UI_HIDDEN and TRIM_MEMORY_BACKGROUND rather than RUNNING_*).
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW && !isInputViewShown) {
            engine.dictionaryPackChanged(language = null, reload = false)
            ExtraWords.release()
            TypingModel.releaseSharedAsset()
        }
        if (level >= TRIM_MEMORY_RUNNING_LOW) SpeechModel.releaseSoon()
    }
    override fun onDestroy() {
        dropKept()
        getSharedPreferences(StudioTheme.PREFS, MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(themeChanged)
        getSharedPreferences("typing", MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(typingChanged)
        PersonalDictionary.preferences(this).unregisterOnSharedPreferenceChangeListener(dictionaryChanged)
        getSharedPreferences(DictionaryPacks.PREFS, MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(dictionaryPackChanged)
        engine.dictionaryPackChanged(language = null, reload = false)
        ExtraWords.release()
        fieldGeneration++
        studio.reset()
        publishProfile(ProfileSelection.Default)
        words.shutdownNow()
        viewing = false; watchClipboard()
        ClipboardHistory.changed = null; expiry.removeCallbacks(expire); awaitExpiry(false)
        bar?.removeCallbacks(pendingLeave)
        view?.cancelGestures(); view = null; bar = null; engine.surface = null; capture.close(); super.onDestroy()
    }

    private companion object {
        /** A failed voice-only dictation's note stays this long before the keyboard comes back. */
        const val VOICE_NOTE_MS = 1_200L
        /** How long a dictation whose field went away waits, in memory only, to be offered. */
        const val KEPT_MS = 120_000L
        /** Labs › Keyboard › Learn new words' line gives the strip back after this long. */
        const val LEARNED_NOTICE_MS = 4_000L
    }
}
