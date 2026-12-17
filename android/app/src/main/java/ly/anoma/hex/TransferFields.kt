package ly.anoma.hex

import ly.anoma.hex.keyboard.AccessMethod
import ly.anoma.hex.keyboard.AccessSettings
import ly.anoma.hex.keyboard.CustomHeight
import ly.anoma.hex.keyboard.HeldDeleteWords
import ly.anoma.hex.keyboard.DesignedLayout
import ly.anoma.hex.keyboard.HoldDelay
import ly.anoma.hex.keyboard.HoldSpace
import ly.anoma.hex.keyboard.KeyColor
import ly.anoma.hex.keyboard.KeyboardHeight
import ly.anoma.hex.keyboard.KeyClick
import ly.anoma.hex.keyboard.KeyVibration
import ly.anoma.hex.keyboard.LayoutFile
import ly.anoma.hex.keyboard.ReachMode
import ly.anoma.hex.keyboard.StudioColor
import ly.anoma.hex.keyboard.StudioCue
import ly.anoma.hex.keyboard.SolarStyle
import ly.anoma.hex.keyboard.StudioFont
import ly.anoma.hex.keyboard.StudioPalette
import ly.anoma.hex.keyboard.StudioPulse
import ly.anoma.hex.keyboard.StudioShape
import ly.anoma.hex.keyboard.StudioStyle
import ly.anoma.hex.keyboard.StudioTheme
import ly.anoma.hex.keyboard.parseStudioColor
import ly.anoma.hex.speech.DictationLanguage
import ly.anoma.hex.speech.Signature
import ly.anoma.hex.speech.Spoken
import ly.anoma.hex.speech.Style
import ly.anoma.hex.speech.VocabularySpelling
import ly.anoma.hex.speech.WordReplacements
import ly.anoma.hex.words.Json
import ly.anoma.hex.words.JsonRefusal
import ly.anoma.hex.words.StrictJson
import ly.anoma.hex.words.WordsText

internal data class TransferField(
    val store: String,
    val key: String,
    val label: String,
    val pack: Boolean = false,
    val personal: Boolean = false,
    val design: TransferDesign? = null,
    val valid: (Any) -> Boolean = { it is Boolean },
) {
    val id get() = "$store/$key"

    fun accepts(kind: TransferKind, value: Any?) =
        if (design != null) kind == TransferKind.Pack && value != null && valid(value)
        else (kind == TransferKind.Backup || pack) && (value == null || valid(value))
}

// Older packs may name a retired font. The global font choice controls rendering.
private val transferFonts = StudioFont.entries.map { it.name } + listOf("Inter", "Monospace", "Serif")

private fun oneOf(keys: List<String>): (Any) -> Boolean = { it is String && it in keys }
private fun number(range: IntRange): (Any) -> Boolean = { it is Int && it in range }
private fun replacements(value: Any) =
    value is String && value.count { it == '\n' } < WordReplacements.maxCount &&
        value.count { it == '\t' } <= WordReplacements.maxCount &&
        WordReplacements.encode(WordReplacements.decode(value)) == value

internal val transferFields = buildList<TransferField> {
    fun typing(key: String, label: String, pack: Boolean = false, valid: (Any) -> Boolean = { it is Boolean }) =
        add(TransferField("typing", key, label, pack = pack, valid = valid))
    fun speech(key: String, label: String, personal: Boolean = false, valid: (Any) -> Boolean = { it is Boolean }) =
        add(TransferField("speech", key, label, personal = personal, valid = valid))

    typing("layout", "Keyboard layout", true, { it is String && Spoken.matching(it) != null })
    typing("arabicLayout", "Arabic layout option", true)
    typing("compactGerman", "Compact German layout", true)
    typing("hungarianQwerty", "Hungarian QWERTY layout", true)
    typing("swiftKeyLayout", "SwiftKey-style layout", true)
    typing("numberRow", "Number row", true)
    typing("letterSymbols", "Symbols on letter keys", true)
    typing("localCurrency", "Local currency", true)
    typing("hexKeyLeft", "Microphone on the left", true)
    typing("iconStyle", "Solar icon style", true, oneOf(SolarStyle.entries.map { it.name }))
    typing("appFont", "App and keyboard font", true, oneOf(transferFonts))
    typing("voiceButton", "Show microphone key", true)
    typing("keyboardTools", "Keyboard tools", true)
    typing("calculatorHints", "Calculator suggestions", true)
    typing("toolsBetweenWords", "Tools between words", true)
    typing("keyboardHeight", "Keyboard height", true, oneOf(KeyboardHeight.entries.map { it.key }))
    typing("customKeyboardHeight", "Custom keyboard height", true)
    typing("customKeyboardHeightPercent", "Custom keyboard height (%)", true, number(CustomHeight.MIN..CustomHeight.MAX))
    typing("holdSpace", "Hold Space action", true, oneOf(HoldSpace.entries.map { it.key }))
    typing("spaceHoldCursor", "Legacy Hold Space cursor setting", true)
    typing("holdDelay", "Hold delay", true, oneOf(HoldDelay.entries.map { it.key }))
    typing("holdDelayCustom", "Custom hold delay (ms)", true, number(HoldDelay.CUSTOM_MIN..HoldDelay.CUSTOM_MAX))
    typing("keyColors", "Keyboard theme enabled", true)
    typing("keyColor", "Keyboard theme", true, oneOf(KeyColor.entries.map { it.key }))

    for (profile in TypingProfile.entries) {
        val name = profile.name
        add(TransferField(TransferDesign.Layout.store, name, "$name custom layout", pack = true,
            design = TransferDesign.Layout, valid = { it is String && transferLayout(it) != null }))
        add(TransferField(TransferDesign.Theme.store, name, "$name Studio theme", pack = true,
            design = TransferDesign.Theme, valid = { value ->
                value is String && transferTheme(value)?.let { it != StudioStyle() } == true
            }))
    }

    typing("autoCapitalize", "Auto-capitalisation")
    typing("autocorrect", "Autocorrect")
    typing("suggestSwearWords", "Suggest swear words")
    typing("spatial", "Spatial typing")
    typing("swipe", "Swipe typing")
    typing("popups", "Key pop-ups")
    typing("haptics", "Haptics")
    typing("keySounds", "Key sounds")
    typing("keyClickVolume", "Custom key volume")
    typing("keyClickPercent", "Key volume (%)", valid = number(KeyClick.MIN..KeyClick.MAX))
    typing("keyVibration", "Custom vibration strength")
    typing("keyVibrationPercent", "Vibration strength (%)", valid = number(KeyVibration.MIN..KeyVibration.MAX))
    typing("emojiSuggestions", "Emoji suggestions")
    typing("emojiSearch", "Emoji search")
    typing("emojiFavourites", "Emoji favourites row")
    typing("smartQuotes", "Smart quotes")
    typing("swipeDeleteLetters", "Delete swiped words letter by letter")
    typing("deleteWords", "Delete words when held")
    typing("deleteWordsDelay", "Initial word delete delay (ms)", valid = number(HeldDeleteWords.DELAY_MIN..HeldDeleteWords.DELAY_MAX))
    typing("deleteWordsSpeedup", "Word delete acceleration (%)", valid = number(HeldDeleteWords.SPEEDUP_MIN..HeldDeleteWords.SPEEDUP_MAX))
    typing("marksTakeFixSpace", "Punctuation after autocorrect")
    typing("marksKeepSpace", "Space after punctuation")
    typing("closingQuoteTakesSpace", "Closing quotes take the space")
    typing("slideTicks", "Haptic ticks while sliding")
    typing("letterSpaces", "Letters over the Space bar")
    typing("shiftedWords", "Whole word one key off")
    typing("hardwareKeyboard", "Physical keyboard support")
    typing("testKeyboardOnHome", "Test keyboard on Home")
    for (profile in TypingProfile.entries) {
        typing("profile.correction.${profile.name}", "${profile.name} correction strength",
            valid = oneOf(CorrectionStrength.entries.map { it.name }))
    }
    for (field in ProfileField.entries) {
        typing("profile.field.${field.name}", "${field.label} field profile",
            valid = oneOf(listOf("") + TypingProfile.entries.map { it.name }))
    }

    for (orientation in listOf("portrait", "landscape")) {
        add(TransferField("keyboard_reach", "mode.$orientation", "Keyboard position ($orientation)", pack = true,
            valid = oneOf(ReachMode.entries.map { it.name })))
        add(TransferField("keyboard_reach", "motor_filter.$orientation", "Motor filter ($orientation)"))
        add(TransferField("keyboard_reach", "trackpad.$orientation", "Trackpad ($orientation)", pack = true))
        add(TransferField("keyboard_reach", "flicks.$orientation", "Key flicks ($orientation)", pack = true))
    }
    add(TransferField("access_pad", "method", "Access pad method", valid = oneOf(AccessMethod.entries.map { it.name })))
    val accessIntervals = AccessSettings.intervals.first()..AccessSettings.intervals.last()
    add(TransferField("access_pad", "scan_millis", "Access pad scan interval (ms)", valid = number(accessIntervals)))
    add(TransferField("access_pad", "dwell_millis", "Access pad dwell interval (ms)", valid = number(accessIntervals)))

    speech("style", "Dictation style", valid = oneOf(Style.entries.map { it.name }))
    speech("spoken", "Dictation language", valid = { it is String && DictationLanguage.matching(it) != null })
    speech("clean", "Clean up dictation")
    speech("translation", "Translate dictation")
    speech("lowercase", "Lowercase dictation")
    speech("endWithPeriod", "End dictation with a period")
    speech("formatLists", "Format dictated lists")
    speech("spokenPunctuation", "Spoken punctuation")
    speech("listenForLanguage", "Listen for dictation language")
    speech("longDictation", "Long dictation")

    speech("customVocabulary", "Custom vocabulary enabled", true)
    speech("vocabularyTerms", "Custom vocabulary terms", true) { value ->
        value is String && value.length <= 131_072 && (value.isEmpty() || value.split('\n').let { lines ->
            lines.size <= VocabularySpelling.maxTermCount &&
                lines.none(WordsText::lineHidden) && VocabularySpelling.sanitize(lines) == lines
        })
    }
    speech("wordReplacements", "Dictation word replacements", true, ::replacements)
    speech("signature", "Dictation signature enabled", true)
    speech("signatureText", "Dictation signature text", true) {
        it is String && it.length <= 1_024 && Signature.textProblem(it) == null
    }
    speech("signatureSameLine", "Dictation signature on the same line", true)
    for (profile in TypingProfile.entries) {
        val name = profile.name
        add(TransferField("voice_studio", "$name/review", "$name dictation review"))
        add(TransferField("voice_studio", "$name/translate", "$name dictation translation"))
        add(TransferField("voice_studio", "$name/style", "$name dictation style",
            valid = oneOf(VoiceStyle.entries.map { it.name })))
        add(TransferField("voice_studio", "$name/customPolish", "$name custom dictation polish"))
        add(TransferField("voice_studio", "$name/customLists", "$name custom dictation lists"))
        add(TransferField("voice_studio", "$name/cards", "$name dictation pronunciation cards",
            personal = true, valid = ::replacements))
    }
}.associateBy(TransferField::id)

internal enum class TransferDesign(val store: String) {
    Layout("key_layout"),
    Theme(StudioTheme.PREFS),
}

internal fun transferLayout(value: String): DesignedLayout? {
    if (value.length > LayoutFile.LIMIT || value.encodeToByteArray().size > LayoutFile.LIMIT) return null
    return try {
        LayoutFile.decode(value)
    } catch (_: JsonRefusal) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}

private val styleBooleans = setOf("enabled", "hints", "boldHints", "reducedMotion", "silent")
private val styleNumbers = setOf("radius", "border", "labelPercent", "weight", "hintPercent", "stripSize", "intensity")
private val styleKeys = styleBooleans + styleNumbers + setOf("palette", "shape", "font", "colors", "patterns")

/** Studio's on-disk reader is lenient. A pack must match the exact, data-only schema it writes. */
internal fun transferTheme(value: String): StudioStyle? {
    if (value.length > 4_096) return null
    val fields = try {
        (StrictJson.parse(value, maxDepth = 2) as? Json.Obj)?.members
    } catch (_: JsonRefusal) {
        null
    } ?: return null
    if (fields.keys != styleKeys) return null

    val flags = mutableMapOf<String, Boolean>()
    for (key in styleBooleans) flags[key] = (fields[key] as? Json.Bool)?.value ?: return null
    fun integer(key: String) = (fields[key] as? Json.Num)?.text?.toIntOrNull()
    val radius = integer("radius")?.takeIf { it in 0..24 } ?: return null
    val border = integer("border")?.takeIf { it in 0..3 } ?: return null
    val label = integer("labelPercent")?.takeIf { it in 80..130 } ?: return null
    val weight = integer("weight")?.takeIf { it in setOf(0, 400, 500, 600, 700) } ?: return null
    val hint = integer("hintPercent")?.takeIf { it in 80..140 } ?: return null
    val strip = integer("stripSize")?.takeIf { it in 12..20 } ?: return null
    val intensity = integer("intensity")?.takeIf { it == 0 || it in 5..100 } ?: return null

    val paletteName = (fields["palette"] as? Json.Str)?.value ?: return null
    val palette = StudioPalette.saved(paletteName) ?: return null
    val shape = StudioShape.entries.firstOrNull { fields["shape"] == Json.Str(it.name) } ?: return null
    val font = (fields["font"] as? Json.Str)?.value ?: return null
    if (font !in transferFonts && font != "Default") return null
    val colors = mutableMapOf<StudioColor, Int>()
    for ((key, raw) in (fields["colors"] as? Json.Obj)?.members ?: return null) {
        val role = StudioColor.entries.firstOrNull { it.name == key } ?: return null
        val text = (raw as? Json.Str)?.value ?: return null
        if (text.length != 7 || text.first() != '#') return null
        colors[role] = parseStudioColor(text) ?: return null
    }
    val patterns = mutableMapOf<StudioCue, StudioPulse>()
    for ((key, raw) in (fields["patterns"] as? Json.Obj)?.members ?: return null) {
        val cue = StudioCue.entries.firstOrNull { it.name == key } ?: return null
        patterns[cue] = StudioPulse.entries.firstOrNull { raw == Json.Str(it.name) } ?: return null
    }
    return StudioStyle(
        enabled = flags.getValue("enabled"), palette = palette, colors = colors.toSortedMap(), shape = shape,
        radius = radius, border = if (paletteName == "Contrast") 0 else border, labelPercent = label, weight = weight,
        hints = flags.getValue("hints"), hintPercent = hint, boldHints = flags.getValue("boldHints"),
        stripSize = strip, reducedMotion = flags.getValue("reducedMotion"), silent = flags.getValue("silent"),
        intensity = intensity, patterns = patterns.toSortedMap(),
    )
}
