package ly.anoma.hex

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Typeface
import android.graphics.fonts.Font as NativeFont
import android.graphics.fonts.FontFamily as NativeFontFamily
import android.widget.TextView
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import ly.anoma.hex.keyboard.StudioFont
import ly.anoma.hex.typing.TypingPreferences

@OptIn(ExperimentalTextApi::class)
private fun variableFont(resource: Int) = FontFamily(*listOf(400, 450, 500, 550, 600, 700).map { w ->
    Font(resource, weight = FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
}.toTypedArray())

private val googleSansFlex by lazy { variableFont(R.font.google_sans_flex) }
private val inter by lazy { variableFont(R.font.inter_variable) }

internal fun StudioFont.family(): FontFamily = when (this) {
    StudioFont.Imported -> googleSansFlex
    StudioFont.GoogleSansFlex, StudioFont.Default -> googleSansFlex
    StudioFont.Inter -> inter
    StudioFont.System -> FontFamily.Default
    StudioFont.Monospace -> FontFamily.Monospace
    StudioFont.Serif -> FontFamily.Serif
}

internal val appFontFamily: FontFamily?
    @Composable get() = MaterialTheme.typography.bodyLarge.fontFamily

@Composable
internal fun kernTypography(): Typography {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("typing", Context.MODE_PRIVATE) }
    val typing = remember(prefs) { TypingPreferences(prefs) }
    var font by remember(typing) { mutableStateOf(typing.appFont) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == TypingPreferences.APP_FONT || key == null) font = typing.appFont
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return remember(font) { typography(font.family()) }
}

private fun typography(family: FontFamily): Typography {
    fun TextStyle.styled() = copy(fontFamily = family, fontFeatureSettings = "tnum")
    return Typography().run {
        copy(
            displayLarge = displayLarge.styled(),
            displayMedium = displayMedium.styled(),
            displaySmall = displaySmall.styled(),
            headlineLarge = headlineLarge.styled(),
            headlineMedium = headlineMedium.styled(),
            headlineSmall = headlineSmall.styled(),
            titleLarge = titleLarge.styled(),
            titleMedium = titleMedium.styled(),
            titleSmall = titleSmall.styled(),
            bodyLarge = bodyLarge.styled(),
            bodyMedium = bodyMedium.styled(),
            bodySmall = bodySmall.styled(),
            labelLarge = labelLarge.styled(),
            labelMedium = labelMedium.styled(),
            labelSmall = labelSmall.styled(),
        )
    }
}

// Reuse native faces across fields. Android fills in missing scripts and emoji.
private val faces = mutableMapOf<Pair<StudioFont, Int>, Typeface>()
internal fun TextView.useKernFont(weight: Int, font: StudioFont = TypingPreferences(context).appFont) {
    if (font == StudioFont.Imported) {
        val imported = KeyboardFontFile.face(context)
        if (imported != null) {
            typeface = Typeface.create(imported, weight, false)
            return
        }
        return useKernFont(weight)
    }
    typeface = faces.getOrPut(font to weight) {
        when (font) {
            StudioFont.System -> Typeface.create(Typeface.DEFAULT, weight, false)
            StudioFont.Monospace -> Typeface.create(Typeface.MONOSPACE, weight, false)
            StudioFont.Serif -> Typeface.create(Typeface.SERIF, weight, false)
            else -> {
                val resource = if (font == StudioFont.Inter) R.font.inter_variable else R.font.google_sans_flex
                val face = NativeFont.Builder(resources, resource).setWeight(weight)
                    .setFontVariationSettings("'wght' $weight, 'opsz' 14").build()
                Typeface.CustomFallbackBuilder(NativeFontFamily.Builder(face).build()).setSystemFallback("sans-serif").build()
            }
        }
    }
    fontFeatureSettings = "tnum"
}
