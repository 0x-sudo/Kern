package ly.anoma.hex.keyboard

import android.content.Context
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.toArgb

internal fun systemColors(context: Context, dark: Boolean): ColorScheme =
    if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)

internal fun ColorScheme.keyboardPalette(dark: Boolean) = ExpressivePalette(
    background = (if (dark) surfaceContainerLow else surfaceContainerHigh).toArgb(),
    key = (if (dark) surfaceContainerHigh else surfaceContainerLowest).toArgb(),
    ink = onSurface.toArgb(),
    modifier = primaryContainer.toArgb(),
    modifierInk = onPrimaryContainer.toArgb(),
    primary = primary.toArgb(),
    onPrimary = onPrimary.toArgb(),
    accent = tertiary.toArgb(),
    onAccent = onTertiary.toArgb(),
    spaceFill = secondaryContainer.toArgb(),
)

internal data class ExpressivePalette(
    val background: Int,
    val key: Int,
    val ink: Int,
    val modifier: Int,
    val modifierInk: Int,
    val primary: Int,
    val onPrimary: Int,
    val accent: Int,
    val onAccent: Int,
    val spaceFill: Int,
)

/** Lagoon is the fallback for previews without Android resources. */
internal fun expressivePalette(dark: Boolean): ExpressivePalette =
    palettes.getValue(StudioPalette.Lagoon).inMode(dark)

internal fun expressivePalette(mode: StudioPalette, dark: Boolean, wallpaper: Int? = null): ExpressivePalette? {
    val colors = palettes[if (mode == StudioPalette.System || mode == StudioPalette.Wallpaper) StudioPalette.Lagoon else mode]
        ?: return null
    val base = colors.inMode(dark)
    return if (mode == StudioPalette.Wallpaper && wallpaper != null) base.withWallpaper(wallpaper) else base
}

private fun ExpressivePalette.withWallpaper(color: Int): ExpressivePalette {
    val key = studioBlend(key, color, .12)
    val modifier = studioBlend(modifier, color, .12)
    val space = studioBlend(spaceFill, color, .14)
    val background = studioBlend(background, color, .19)
    val primary = studioBlend(primary, color, .48)
    val accent = studioBlend(accent, color, .32)
    // The key, space, and toolbar share an ink. Their surfaces stay in the base palette's lightness range.
    return ExpressivePalette(
        background = background,
        key = key,
        ink = ink,
        modifier = modifier,
        modifierInk = readableInk(modifierInk, modifier),
        primary = primary,
        onPrimary = readableInk(onPrimary, primary),
        accent = accent,
        onAccent = readableInk(onAccent, accent),
        spaceFill = space,
    )
}

private fun readableInk(preferred: Int, surface: Int) =
    if (studioContrast(preferred, surface) >= 4.5) preferred else studioInk(surface)

private data class PaletteModes(val light: ExpressivePalette, val dark: ExpressivePalette) {
    fun inMode(dark: Boolean) = if (dark) this.dark else light
}

// The keyboard tokens from the Expressive prototype, in light and dark.
private val palettes = mapOf(
    StudioPalette.Lagoon to PaletteModes(
        light = ExpressivePalette(
            background = 0xFFD8EAF0.toInt(), key = 0xFFF6FCFF.toInt(), ink = 0xFF122E38.toInt(),
            modifier = 0xFFB5E6F6.toInt(), modifierInk = 0xFF053441.toInt(),
            primary = 0xFF00677B.toInt(), onPrimary = 0xFFFFFFFF.toInt(),
            accent = 0xFFFFB594.toInt(), onAccent = 0xFF4B1F0F.toInt(),
            spaceFill = 0xFFBDDDE6.toInt(),
        ),
        dark = ExpressivePalette(
            background = 0xFF101E25.toInt(), key = 0xFF25363F.toInt(), ink = 0xFFE0F3FC.toInt(),
            modifier = 0xFF184E60.toInt(), modifierInk = 0xFFD0F4FF.toInt(),
            primary = 0xFF83DAF0.toInt(), onPrimary = 0xFF003441.toInt(),
            accent = 0xFFFFB893.toInt(), onAccent = 0xFF532510.toInt(),
            spaceFill = 0xFF344E5A.toInt(),
        ),
    ),
    StudioPalette.Iris to PaletteModes(
        light = ExpressivePalette(
            background = 0xFFEAE5F5.toInt(), key = 0xFFFDFAFF.toInt(), ink = 0xFF2D2440.toInt(),
            modifier = 0xFFE6D9FF.toInt(), modifierInk = 0xFF3E216F.toInt(),
            primary = 0xFF6645A1.toInt(), onPrimary = 0xFFFFFFFF.toInt(),
            accent = 0xFFE1EFA5.toInt(), onAccent = 0xFF273900.toInt(),
            spaceFill = 0xFFDCD2F0.toInt(),
        ),
        dark = ExpressivePalette(
            background = 0xFF201B2A.toInt(), key = 0xFF352F42.toInt(), ink = 0xFFF3EBFF.toInt(),
            modifier = 0xFF503A76.toInt(), modifierInk = 0xFFF2E5FF.toInt(),
            primary = 0xFFD2B7FF.toInt(), onPrimary = 0xFF391C65.toInt(),
            accent = 0xFFD9EE9A.toInt(), onAccent = 0xFF253700.toInt(),
            spaceFill = 0xFF494059.toInt(),
        ),
    ),
    StudioPalette.Fern to PaletteModes(
        light = ExpressivePalette(
            background = 0xFFD8EBE0.toInt(), key = 0xFFF6FFF9.toInt(), ink = 0xFF182E25.toInt(),
            modifier = 0xFFB5F2D8.toInt(), modifierInk = 0xFF00382E.toInt(),
            primary = 0xFF006754.toInt(), onPrimary = 0xFFFFFFFF.toInt(),
            accent = 0xFFFFDB85.toInt(), onAccent = 0xFF402D00.toInt(),
            spaceFill = 0xFFB8DDCC.toInt(),
        ),
        dark = ExpressivePalette(
            background = 0xFF102321.toInt(), key = 0xFF263D39.toInt(), ink = 0xFFDFF9EE.toInt(),
            modifier = 0xFF19554B.toInt(), modifierInk = 0xFFC4FCE8.toInt(),
            primary = 0xFF85E2C5.toInt(), onPrimary = 0xFF00382D.toInt(),
            accent = 0xFFFFDF8F.toInt(), onAccent = 0xFF432E00.toInt(),
            spaceFill = 0xFF38564D.toInt(),
        ),
    ),
    StudioPalette.Orchard to PaletteModes(
        light = ExpressivePalette(
            background = 0xFFE1ECD8.toInt(), key = 0xFFF9FFF3.toInt(), ink = 0xFF203517.toInt(),
            modifier = 0xFFC8EDB1.toInt(), modifierInk = 0xFF17380C.toInt(),
            primary = 0xFF386823.toInt(), onPrimary = 0xFFFFFFFF.toInt(),
            accent = 0xFFF7BCDC.toInt(), onAccent = 0xFF501534.toInt(),
            spaceFill = 0xFFC7DEB9.toInt(),
        ),
        dark = ExpressivePalette(
            background = 0xFF182116.toInt(), key = 0xFF2D3B29.toInt(), ink = 0xFFE9F7DD.toInt(),
            modifier = 0xFF385F26.toInt(), modifierInk = 0xFFE0F9CF.toInt(),
            primary = 0xFFAAE08F.toInt(), onPrimary = 0xFF173906.toInt(),
            accent = 0xFFFFB2CE.toInt(), onAccent = 0xFF501334.toInt(),
            spaceFill = 0xFF425839.toInt(),
        ),
    ),
    StudioPalette.Periwinkle to PaletteModes(
        light = ExpressivePalette(
            background = 0xFFE5E9F5.toInt(), key = 0xFFFBFBFF.toInt(), ink = 0xFF1D2945.toInt(),
            modifier = 0xFFD4DFFF.toInt(), modifierInk = 0xFF152C62.toInt(),
            primary = 0xFF405997.toInt(), onPrimary = 0xFFFFFFFF.toInt(),
            accent = 0xFFFFB4A6.toInt(), onAccent = 0xFF53190E.toInt(),
            spaceFill = 0xFFCED8F0.toInt(),
        ),
        dark = ExpressivePalette(
            background = 0xFF151D2C.toInt(), key = 0xFF28344B.toInt(), ink = 0xFFE3EBFF.toInt(),
            modifier = 0xFF334D80.toInt(), modifierInk = 0xFFDCE8FF.toInt(),
            primary = 0xFFB1C7FF.toInt(), onPrimary = 0xFF092D6D.toInt(),
            accent = 0xFFFFB9A6.toInt(), onAccent = 0xFF562014.toInt(),
            spaceFill = 0xFF3A4C6E.toInt(),
        ),
    ),
    StudioPalette.Apricot to PaletteModes(
        light = ExpressivePalette(
            background = 0xFFF4E6DC.toInt(), key = 0xFFFFFAF6.toInt(), ink = 0xFF382218.toInt(),
            modifier = 0xFFFFDBB9.toInt(), modifierInk = 0xFF522400.toInt(),
            primary = 0xFF924100.toInt(), onPrimary = 0xFFFFFFFF.toInt(),
            accent = 0xFFA6E7DC.toInt(), onAccent = 0xFF053A34.toInt(),
            spaceFill = 0xFFF2D1BA.toInt(),
        ),
        dark = ExpressivePalette(
            background = 0xFF271D18.toInt(), key = 0xFF413127.toInt(), ink = 0xFFFFF0E1.toInt(),
            modifier = 0xFF744120.toInt(), modifierInk = 0xFFFFE6D5.toInt(),
            primary = 0xFFFFBB82.toInt(), onPrimary = 0xFF4B2406.toInt(),
            accent = 0xFFA6E7DC.toInt(), onAccent = 0xFF023932.toInt(),
            spaceFill = 0xFF594135.toInt(),
        ),
    ),
)
