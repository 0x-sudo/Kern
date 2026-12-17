package ly.anoma.hex

import android.content.Context
import ly.anoma.hex.speech.DictationLanguage
import ly.anoma.hex.speech.SpeechOptions
import ly.anoma.hex.speech.SpokenText
import ly.anoma.hex.speech.Style
import ly.anoma.hex.speech.WordReplacement
import ly.anoma.hex.speech.WordReplacements

internal enum class VoiceStyle(val title: Int, val detail: Int) {
    Default(R.string.voice_studio_style_default, R.string.voice_studio_style_default_detail),
    Professional(R.string.voice_studio_style_professional, R.string.voice_studio_style_professional_detail),
    Developer(R.string.voice_studio_style_developer, R.string.voice_studio_style_developer_detail),
    Meeting(R.string.voice_studio_style_meeting, R.string.voice_studio_style_meeting_detail),
    Custom(R.string.voice_studio_style_custom, R.string.voice_studio_style_custom_detail),
}

internal data class VoiceFormat(
    val style: VoiceStyle = VoiceStyle.Default,
    val customPolish: Boolean = false,
    val customLists: Boolean = false,
) {
    fun options(base: SpeechOptions): SpeechOptions = when (style) {
        VoiceStyle.Default -> base
        VoiceStyle.Professional -> base.copy(style = Style.Polished, lowercase = false, endWithPeriod = true)
        VoiceStyle.Developer -> base.copy(style = Style.Verbatim, lowercase = false)
        VoiceStyle.Meeting -> base.copy(style = Style.Notes, formatLists = true, lowercase = false)
        VoiceStyle.Custom -> base.copy(
            style = if (customPolish) Style.Polished else if (customLists) Style.Notes else Style.Verbatim,
            formatLists = customLists, lowercase = false, endWithPeriod = customPolish,
        )
    }
}

internal class VoiceStudioStore(context: Context, profile: String) {
    private val prefs = context.getSharedPreferences("voice_studio", Context.MODE_PRIVATE)
    private val key = "$profile/"

    var review: Boolean
        get() = prefs.getBoolean(key + "review", false)
        set(value) { prefs.edit().putBoolean(key + "review", value).apply() }

    var translate: Boolean
        get() = prefs.getBoolean(key + "translate", false)
        set(value) { prefs.edit().putBoolean(key + "translate", value).apply() }

    var style: VoiceFormat
        get() {
            val name = prefs.getString(key + "style", null)
            return VoiceFormat(VoiceStyle.entries.firstOrNull { it.name == name } ?: VoiceStyle.Default,
                prefs.getBoolean(key + "customPolish", false), prefs.getBoolean(key + "customLists", false))
        }
        set(value) {
            prefs.edit().putString(key + "style", value.style.name)
                .putBoolean(key + "customPolish", value.customPolish)
                .putBoolean(key + "customLists", value.customLists).apply()
        }

    var cards: List<WordReplacement>
        get() = WordReplacements.decode(prefs.getString(key + "cards", null).orEmpty())
        set(value) { prefs.edit().putString(key + "cards", WordReplacements.encode(value)).apply() }

    fun format(transcript: String, language: String): String {
        val settings = style
        val formatted = if (settings.style == VoiceStyle.Default) transcript else {
            val base = SpeechOptions(Style.Polished, DictationLanguage.matching(language) ?: DictationLanguage.English,
                clean = false, translate = false)
            SpokenText.format(transcript, settings.options(base))
        }
        return WordReplacements.apply(cards, formatted)
    }
}

/** For automatic language selection among several candidates the native decoder still translates only Spanish. */
internal fun voiceStudioCanTranslate(spoken: DictationLanguage, candidates: List<DictationLanguage>): Boolean =
    spoken != DictationLanguage.English && candidates.size <= 1 && (candidates.isEmpty() || candidates[0] == spoken)
