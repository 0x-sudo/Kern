package ly.anoma.hex.keyboard

import android.app.WallpaperManager
import android.content.Context
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.widget.TextView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import ly.anoma.hex.KeyboardFontFile
import ly.anoma.hex.Profiles
import ly.anoma.hex.useKernFont
import ly.anoma.hex.typing.TypingPreferences
import org.json.JSONObject
import kotlin.math.pow
import kotlin.math.roundToInt

internal enum class StudioPalette(val label: String) {
    System("System colors"),
    Lagoon("Lagoon"), Iris("Iris"), Fern("Fern"), Orchard("Orchard"), Periwinkle("Periwinkle"), Apricot("Apricot"),
    Wallpaper("Wallpaper"), Oled("OLED"), Custom("Custom");

    companion object {
        fun saved(name: String) = if (name == "Contrast") System else entries.firstOrNull { it.name == name }
    }
}
internal enum class StudioShape { Grouped, Rounded, Square, Pill }
internal enum class StudioFont(val label: String) {
    GoogleSansFlex("Google Sans Flex"), System("System"), Imported("Imported");

    companion object {
        fun appChoice(name: String?) = entries.firstOrNull { it.name == name } ?: GoogleSansFlex
    }
}
internal enum class StudioColor(val label: String) {
    Background("Keyboard background"), Key("Key fill"), Modifier("Modifier fill"), Pressed("Pressed fill"),
    Ink("Key labels"), Hint("Hints"), Border("Key border"), Strip("Suggestion strip"),
    StripInk("Strip text"), Popup("Popup fill"), PopupInk("Popup text"), Swipe("Swipe trail")
}

internal data class StudioStyle(
    val enabled: Boolean = false,
    val palette: StudioPalette = StudioPalette.System,
    val colors: Map<StudioColor, Int> = emptyMap(),
    val shape: StudioShape = StudioShape.Grouped,
    val radius: Int = 7,
    val border: Int = 0,
    // Font and icons are global. Old profile files still require the font field.
    val font: StudioFont = StudioFont.GoogleSansFlex,
    val icons: SolarStyle = SolarStyle.BoldDuotone,
    val labelPercent: Int = 100,
    val weight: Int = 0,
    val hints: Boolean = true,
    val hintPercent: Int = 100,
    val boldHints: Boolean = false,
    val stripSize: Int = 16,
    val reducedMotion: Boolean = false,
    val silent: Boolean = false,
    val intensity: Int = 0,
    val patterns: Map<StudioCue, StudioPulse> = emptyMap(),
) {
    val effectiveShape: StudioShape get() = if (enabled) shape else StudioShape.Grouped
    val effectivePalette: StudioPalette get() = if (enabled) palette else StudioPalette.System

    fun radius(default: Float) = when (effectiveShape) {
        StudioShape.Grouped -> default
        StudioShape.Rounded -> radius.toFloat()
        StudioShape.Square -> 0f
        StudioShape.Pill -> 100f
    }

    fun type(view: TextView, defaultWeight: Int, hint: Boolean = false) {
        val chosenWeight = when {
            !enabled -> defaultWeight
            hint -> if (boldHints) 700 else defaultWeight
            weight == 0 -> defaultWeight
            else -> weight
        }
        view.useKernFont(chosenWeight, font)
    }

    fun encode() = JSONObject().apply {
        put("enabled", enabled); put("palette", palette.name); put("shape", shape.name)
        put("radius", radius); put("border", border); put("font", "Default")
        put("labelPercent", labelPercent); put("weight", weight); put("hints", hints)
        put("hintPercent", hintPercent); put("boldHints", boldHints); put("stripSize", stripSize)
        put("reducedMotion", reducedMotion); put("silent", silent); put("intensity", intensity)
        put("colors", JSONObject().apply { colors.forEach { (role, rgb) -> put(role.name, formatStudioColor(rgb)) } })
        put("patterns", JSONObject().apply { patterns.forEach { (cue, pulse) -> put(cue.name, pulse.name) } })
    }.toString()

    companion object {
        fun decode(raw: String?): StudioStyle {
            if (raw == null) return StudioStyle()
            val data = try { JSONObject(raw) } catch (_: org.json.JSONException) { return StudioStyle() }
            val palette = data.optString("palette")
            val colors = data.optJSONObject("colors")
            val patterns = data.optJSONObject("patterns")
            return StudioStyle(
                enabled = data.optBoolean("enabled"),
                palette = StudioPalette.saved(palette) ?: StudioPalette.System,
                colors = StudioColor.entries.mapNotNull { role ->
                    colors?.optString(role.name)?.let(::parseStudioColor)?.let { role to it }
                }.toMap(),
                shape = StudioShape.entries.firstOrNull { it.name == data.optString("shape") } ?: StudioShape.Grouped,
                radius = data.optInt("radius", 7).coerceIn(0, 24),
                border = if (palette == "Contrast") 0 else data.optInt("border").coerceIn(0, 3),
                labelPercent = data.optInt("labelPercent", 100).coerceIn(80, 130),
                weight = data.optInt("weight").takeIf { it in setOf(400, 500, 600, 700) } ?: 0,
                hints = data.optBoolean("hints", true),
                hintPercent = data.optInt("hintPercent", 100).coerceIn(80, 140),
                boldHints = data.optBoolean("boldHints"),
                stripSize = data.optInt("stripSize", 16).coerceIn(12, 20),
                reducedMotion = data.optBoolean("reducedMotion"),
                silent = data.optBoolean("silent"),
                intensity = data.optInt("intensity").let { if (it == 0) 0 else it.coerceIn(5, 100) },
                patterns = StudioCue.entries.mapNotNull { cue ->
                    StudioPulse.entries.firstOrNull { it.name == patterns?.optString(cue.name) }?.let { cue to it }
                }.toMap(),
            )
        }
    }
}

internal object StudioTheme {
    const val PREFS = "keyboard_studio"
    private val byProfile = mutableMapOf<String, StudioStyle>()
    private val wallpaperColors = MutableStateFlow<Int?>(null)
    val wallpaper = wallpaperColors.asStateFlow()
    private var wallpaperWatching = false

    @Synchronized
    fun style(context: Context, profile: String = Profiles.active): StudioStyle = byProfile.getOrPut(profile) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        StudioStyle.decode(prefs.getString(profile, null))
    }

    @Synchronized
    fun save(context: Context, profile: String, style: StudioStyle) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        byProfile[profile] = style
        if (style == StudioStyle()) prefs.edit().remove(profile).apply()
        else prefs.edit().putString(profile, style.encode()).apply()
    }

    fun forKeyboard(context: Context): StudioStyle {
        val typing = TypingPreferences(context)
        val font = typing.appFont
        val resolved = if (font == StudioFont.Imported && KeyboardFontFile.face(context) == null)
            StudioFont.GoogleSansFlex else font
        return style(context).copy(font = resolved, icons = typing.icons)
    }

    fun wallpaperColor(context: Context): Int? {
        watchWallpaper(context)
        return wallpaper.value
    }

    @Synchronized
    private fun watchWallpaper(context: Context) {
        if (wallpaperWatching) return
        wallpaperWatching = true
        val app = context.applicationContext
        // The first wallpaper query can block on the system; the input window uses system colors until it returns.
        Thread({
            runCatching {
                val manager = WallpaperManager.getInstance(app)
                manager.addOnColorsChangedListener({ colors, which ->
                    if (which and WallpaperManager.FLAG_SYSTEM != 0)
                        wallpaperColors.value = colors?.primaryColor?.toArgb()
                }, Handler(Looper.getMainLooper()))
                wallpaperColors.compareAndSet(null, manager.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)?.primaryColor?.toArgb())
            }
        }, "hex-wallpaper-colors").start()
    }
}

internal fun Configuration.studioDark() = (uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

internal fun parseStudioColor(text: String): Int? {
    val rgb = text.trim().removePrefix("#")
    if (rgb.length != 6 || rgb.any { it !in "0123456789abcdefABCDEF" }) return null
    return rgb.toInt(16) or 0xFF000000.toInt()
}

internal fun formatStudioColor(color: Int) = "#" + (color and 0xFFFFFF).toString(16).padStart(6, '0').uppercase()

internal fun studioBlend(base: Int, over: Int, amount: Double): Int {
    fun channel(shift: Int): Int {
        val a = (base ushr shift) and 255
        val b = (over ushr shift) and 255
        return (a + (b - a) * amount).roundToInt() shl shift
    }
    return 0xFF000000.toInt() or channel(16) or channel(8) or channel(0)
}

internal fun studioContrast(ink: Int, surface: Int): Double {
    fun luma(color: Int): Double {
        fun linear(shift: Int): Double {
            val sRgb = ((color ushr shift) and 255) / 255.0
            return if (sRgb <= .04045) sRgb / 12.92 else ((sRgb + .055) / 1.055).pow(2.4)
        }
        return .2126 * linear(16) + .7152 * linear(8) + .0722 * linear(0)
    }
    val actualInk = if (ink ushr 24 == 255) ink else studioBlend(surface, ink, (ink ushr 24) / 255.0)
    val a = luma(actualInk)
    val b = luma(surface)
    return (maxOf(a, b) + .05) / (minOf(a, b) + .05)
}

internal fun studioInk(surface: Int) =
    if (studioContrast(0xFF000000.toInt(), surface) >= studioContrast(0xFFFFFFFF.toInt(), surface))
        0xFF000000.toInt() else 0xFFFFFFFF.toInt()
