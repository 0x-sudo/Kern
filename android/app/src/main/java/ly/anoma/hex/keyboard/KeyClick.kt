package ly.anoma.hex.keyboard

import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import ly.anoma.hex.typing.TypingPreferences
import kotlin.math.pow

/** Android checks Touch sounds for its default click. The volume overload requires an explicit check. */
internal object KeyClick {
    const val MIN = 5
    const val MAX = 100
    const val STEP = 5
    const val DEFAULT = 50
    /** Each 10% below 100 is this many dB quieter, so 50% is -15 dB and 5% is -28.5 dB. */
    private const val DB_PER_TEN = 3f

    fun clamp(percent: Int) = percent.coerceIn(MIN, MAX)

    /** The raw amplitude scalar [AudioManager.playSoundEffect] takes for [percent]: 1 at 100%, 3 dB less per 10%. */
    fun scalar(percent: Int): Float = 10f.pow((clamp(percent) - MAX) / 10f * DB_PER_TEN / 20f)

    fun play(context: Context, sound: Int, typing: TypingPreferences, preview: Int? = null) {
        if (!typing.keySounds) return
        val studio = StudioTheme.style(context)
        if (studio.enabled && studio.silent) return
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        val percent = preview ?: typing.clickPercent
        if (percent == null) { audio.playSoundEffect(sound); return }
        if (touchSounds(context)) audio.playSoundEffect(sound, scalar(percent))
    }

    /** Android's Touch sounds (Sound & vibration › Touch sounds), on unless the phone says off. */
    private fun touchSounds(context: Context) =
        Settings.System.getInt(context.contentResolver, Settings.System.SOUND_EFFECTS_ENABLED, 1) != 0
}
