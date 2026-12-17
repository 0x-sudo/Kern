package ly.anoma.hex

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Typeface
import android.graphics.fonts.Font as NativeFont
import android.graphics.fonts.FontFamily as NativeFontFamily
import android.widget.TextView
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import ly.anoma.hex.keyboard.SolarStyle
import ly.anoma.hex.keyboard.StudioFont
import ly.anoma.hex.typing.TypingPreferences

@OptIn(ExperimentalTextApi::class)
private fun variableFont(resource: Int) = FontFamily(*listOf(400, 450, 500, 550, 600, 700).map { w ->
    Font(resource, weight = FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
}.toTypedArray())

private val googleSansFlex by lazy { variableFont(R.font.google_sans_flex) }
internal fun StudioFont.family(): FontFamily =
    if (this == StudioFont.System) FontFamily.Default else googleSansFlex

internal val appFontFamily: FontFamily?
    @Composable get() = MaterialTheme.typography.bodyLarge.fontFamily

internal val LocalIcons = staticCompositionLocalOf { SolarStyle.BoldDuotone }

@Composable
internal fun KernMaterialTheme(colors: ColorScheme, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("typing", Context.MODE_PRIVATE) }
    val typing = remember(prefs) { TypingPreferences(prefs) }
    var font by remember(typing) { mutableStateOf(typing.appFont) }
    var icons by remember(typing) { mutableStateOf(typing.icons) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == TypingPreferences.ICONS || key == null) icons = typing.icons
            if (key == TypingPreferences.APP_FONT || key == null) font = typing.appFont
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    CompositionLocalProvider(LocalIcons provides icons) {
        MaterialExpressiveTheme(colorScheme = colors, typography = remember(font) { typography(font.family()) }, content = content)
    }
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
        typeface = if (imported == null) Typeface.create(Typeface.DEFAULT, weight, false)
            else Typeface.create(imported, weight, false)
        return
    }
    typeface = faces.getOrPut(font to weight) {
        when (font) {
            StudioFont.System -> Typeface.create(Typeface.DEFAULT, weight, false)
            else -> {
                val face = NativeFont.Builder(resources, R.font.google_sans_flex).setWeight(weight)
                    .setFontVariationSettings("'wght' $weight, 'opsz' 14").build()
                Typeface.CustomFallbackBuilder(NativeFontFamily.Builder(face).build()).setSystemFallback("sans-serif").build()
            }
        }
    }
    fontFeatureSettings = "tnum"
}
