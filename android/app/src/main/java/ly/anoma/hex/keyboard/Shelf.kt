package ly.anoma.hex.keyboard

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import ly.anoma.hex.Profiles

/** An explicitly filled shelf. No clipboard listener, files or pins. The app process owns its lifetime. */
internal object Shelf {
    private val contents = HashMap<String, List<String>>()
    private var watching = false
    private val changes = MutableStateFlow(0L)
    val revision = changes.asStateFlow()

    private val lockCycle = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF || intent.action == Intent.ACTION_USER_PRESENT) clearAll()
        }
    }

    @Synchronized fun add(context: Context, text: String): Boolean {
        if (Profiles.shielded || text.isBlank() || text.length > ClipboardRules.MAX_LENGTH) return false
        val profile = Profiles.active
        val app = context.applicationContext
        if (!watching) {
            val filter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_USER_PRESENT) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                app.registerReceiver(lockCycle, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                app.registerReceiver(lockCycle, filter)
            }
            watching = true
        }
        if (!unlocked(app) || Profiles.shielded || Profiles.active != profile) return false
        contents[profile] = insert(contents[profile].orEmpty(), text)
        changes.value++
        return true
    }

    @Synchronized fun items(context: Context): List<String> =
        if (Profiles.shielded) emptyList() else inspect(context, Profiles.active)

    @Synchronized fun inspect(context: Context, profile: String): List<String> =
        if (unlocked(context)) contents[profile].orEmpty() else emptyList()

    @Synchronized fun delete(profile: String, text: String) {
        contents[profile] = contents[profile].orEmpty().filterNot { it == text }
        changes.value++
    }

    @Synchronized fun clear(profile: String) {
        if (contents.remove(profile) != null) changes.value++
    }

    @Synchronized fun clearAll() {
        if (contents.isEmpty()) return
        contents.clear()
        changes.value++
    }

    private fun unlocked(context: Context): Boolean {
        if (context.getSystemService(PowerManager::class.java)?.isInteractive == true &&
            context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == false) return true
        clearAll()
        return false
    }

    internal fun insert(items: List<String>, text: String): List<String> =
        (listOf(text) + items.filterNot { it == text }).take(ClipboardRules.RECENT)
}
