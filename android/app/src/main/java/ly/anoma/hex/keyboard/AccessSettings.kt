package ly.anoma.hex.keyboard

import android.content.Context
import ly.anoma.hex.R

internal enum class AccessMethod(val title: Int, val help: Int) {
    Tap(R.string.access_tap, R.string.access_tap_help),
    Scan(R.string.access_scan, R.string.access_scan_help),
    Dwell(R.string.access_dwell, R.string.access_dwell_help);

    fun interval(settings: AccessSettings): Long =
        (if (this == Scan) settings.scanMillis else settings.dwellMillis).toLong()
}

internal data class AccessSettings(
    val method: AccessMethod = AccessMethod.Tap,
    val scanMillis: Int = 1500,
    val dwellMillis: Int = 1000,
) {
    fun save(context: Context) {
        prefs(context).edit()
            .putString("method", method.name)
            .putInt("scan_millis", scanMillis)
            .putInt("dwell_millis", dwellMillis)
            .apply()
    }

    companion object {
        val intervals = listOf(600, 1000, 1500, 2000, 3000)

        fun read(context: Context): AccessSettings {
            val prefs = prefs(context)
            val defaults = AccessSettings()
            return AccessSettings(
                method = AccessMethod.entries.firstOrNull { it.name == prefs.getString("method", null) } ?: defaults.method,
                scanMillis = prefs.getInt("scan_millis", defaults.scanMillis).coerceIn(intervals.first(), intervals.last()),
                dwellMillis = prefs.getInt("dwell_millis", defaults.dwellMillis).coerceIn(intervals.first(), intervals.last()),
            )
        }

        private fun prefs(context: Context) = context.getSharedPreferences("access_pad", Context.MODE_PRIVATE)
    }
}
