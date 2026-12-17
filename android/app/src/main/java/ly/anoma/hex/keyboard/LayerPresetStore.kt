package ly.anoma.hex.keyboard

import android.content.Context

internal class LayerPresetStore(context: Context) {
    private val prefs = context.getSharedPreferences("keyboard_layer_presets", Context.MODE_PRIVATE)
    val active get() = LayerPreset.entries.firstOrNull { it.name == prefs.getString("active", null) } ?: LayerPreset.Web

    fun source(preset: LayerPreset): String = prefs.getString(preset.name, null)
        ?.takeIf { LayerPreset.keys(it) != null } ?: preset.defaults

    fun activeKeys(): List<LayerKey.Text> {
        val preset = active
        return LayerPreset.keys(source(preset)) ?: LayerPreset.keys(preset.defaults).orEmpty()
    }

    fun save(preset: LayerPreset, text: String): Boolean {
        if (LayerPreset.keys(text) == null) return false
        prefs.edit().putString(preset.name, text).putString("active", preset.name).apply()
        return true
    }
}