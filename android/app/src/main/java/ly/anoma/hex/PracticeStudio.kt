package ly.anoma.hex

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ly.anoma.hex.typing.KeyPoint
import ly.anoma.hex.typing.TypingPreferences

/** Only handles touches on the studio's own board. It never opens an editor or starts the IME. */
@Composable
internal fun PracticeStudio() {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("practiceStudio", Context.MODE_PRIVATE) }
    val typing = remember(context) { TypingPreferences(context) }
    var totals by remember(prefs) { mutableStateOf(prefs.practiceTotals()) }
    var rounds by remember { mutableStateOf(emptyList<PracticeRound>()) }
    var index by remember { mutableIntStateOf(0) }
    var score by remember { mutableStateOf<PracticeScore?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    var calibration by remember { mutableStateOf<PracticeCalibration?>(null) }
    var pending by remember { mutableStateOf(emptyMap<PracticeTrack, PracticeTotals>()) }
    var finishedTrial by remember { mutableStateOf(false) }
    var reset by remember { mutableStateOf(false) }
    var changeSetting by remember { mutableStateOf<Boolean?>(null) }
    var applied by remember { mutableStateOf<Boolean?>(null) }

    fun close() {
        rounds = emptyList()
        score = null
        calibration = null
        pending = emptyMap()
    }

    fun start(selected: List<PracticeRound>, compare: Boolean = false) {
        finishedTrial = false
        applied = null
        rounds = selected
        index = 0
        calibration = if (compare) PracticeCalibration() else null
    }

    val active = rounds.isNotEmpty()
    BackHandler(enabled = active) { close() }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Label(stringResource(R.string.practice_title), size = 22, weight = FontWeight.SemiBold,
            mod = Modifier.semantics { heading() })
        if (!active) {
            Label(stringResource(R.string.practice_intro), muted = true, lines = Int.MAX_VALUE)
            Card {
                Entry(stringResource(R.string.practice_taps), action = { start(listOf(practiceRounds[0])) })
                Rule()
                Entry(stringResource(R.string.practice_swipes), action = { start(listOf(practiceRounds[4])) })
                Rule()
                Entry(stringResource(R.string.practice_compare), stringResource(R.string.practice_compare_note),
                    noteLines = Int.MAX_VALUE, action = { start(practiceRounds, compare = true) })
            }
            if (finishedTrial) {
                Label(stringResource(R.string.practice_trial_ended), muted = true, lines = Int.MAX_VALUE)
                if (applied != null) {
                    Label(stringResource(if (applied == true) R.string.practice_enabled else R.string.practice_disabled),
                        muted = true, lines = Int.MAX_VALUE)
                }
                Card {
                    Entry(stringResource(R.string.practice_settings), action = { changeSetting = !typing.adaptiveTouch })
                }
            }
            PracticeResults(totals)
            if (totals.isNotEmpty()) Action(stringResource(R.string.practice_reset)) { reset = true }
        } else {
            val round = rounds[index]
            val current = score
            // The score and calibration keep only counters; this revision invalidates the visible target after input.
            val turn = revision
            val calibrating = calibration?.target
            if (calibrating != null) {
                val remaining = PracticeBoardGeometry.letters.length - PracticeBoardGeometry.letters.indexOf(calibrating)
                Label(stringResource(R.string.practice_calibrate, remaining), weight = FontWeight.SemiBold)
                Label(stringResource(R.string.practice_calibrate_note), muted = true, lines = Int.MAX_VALUE)
                PracticeKeys(calibrating.toString(), false, turn, read = { p, _, _, _ ->
                    calibration?.takeIf { it.target == calibrating }?.record(p)
                    revision++
                }, directTap = { char ->
                    if (char == calibrating) {
                        calibration?.record(PracticeBoardGeometry.centres[PracticeBoardGeometry.letters.indexOf(char)])
                        revision++
                    }
                })
            } else {
                val track = practiceTrackLabel(round.track)
                Label(stringResource(R.string.practice_round, index + 1, rounds.size, track),
                    weight = FontWeight.SemiBold, lines = Int.MAX_VALUE)
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Label(round.phrase, size = 24, weight = FontWeight.SemiBold, lines = Int.MAX_VALUE)
                        val target = current?.target
                        val instruction = when {
                            current == null -> stringResource(
                                if (round.track.swipe) R.string.practice_swipe_note else R.string.practice_tap_note,
                            )
                            target == null -> stringResource(R.string.practice_round_done)
                            target == " " -> stringResource(R.string.practice_next_space)
                            else -> stringResource(
                                if (round.track.swipe) R.string.practice_next_swipe else R.string.practice_next_tap, target,
                            )
                        }
                        Label(instruction, muted = true, lines = Int.MAX_VALUE)
                        if (current != null) {
                            Label(stringResource(R.string.practice_progress, current.position, round.targets.size,
                                current.totals.errors, current.totals.corrections), size = 13, muted = true, lines = Int.MAX_VALUE)
                        }
                    }
                }

                val target = current?.target
                when {
                    current == null -> Action(stringResource(R.string.practice_begin)) { score = PracticeScore(round) }
                    target != null -> {
                        fun attempt(correct: Boolean, downAt: Long, upAt: Long, skip: Boolean = false) {
                            if (score !== current || current.target != target) return
                            current.attempt(correct, downAt, upAt, skip)
                            revision++
                        }
                        fun tap(char: Char) {
                            val now = SystemClock.uptimeMillis()
                            attempt(target == char.toString(), now, now)
                        }
                        PracticeKeys(target, round.track.swipe, turn, read = { point, swipeSuccess, start, end ->
                            val correct = if (round.track.swipe) swipeSuccess else {
                                val offsets = calibration?.takeIf { round.track.adaptive }
                                PracticeBoardGeometry.readTap(point, offsets)?.toString() == target
                            }
                            attempt(correct, start, end)
                        }, directTap = ::tap)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!round.track.swipe) Action(stringResource(R.string.practice_space)) { tap(' ') }
                            Action(stringResource(R.string.practice_skip)) {
                                val now = SystemClock.uptimeMillis()
                                attempt(false, now, now, skip = true)
                            }
                        }
                    }
                    else -> Action(stringResource(
                        if (index == rounds.lastIndex) R.string.practice_save else R.string.practice_next_round,
                    )) {
                        val newTotal = (pending[round.track] ?: PracticeTotals()) + current.totals
                        pending = pending + (round.track to newTotal)
                        if (index < rounds.lastIndex) {
                            index++
                            score = null
                        } else {
                            val compare = calibration != null
                            val saved = totals.toMutableMap()
                            for ((track, result) in pending) {
                                val key = if (compare) track.name else "drill_${track.name}"
                                saved[key] = (saved[key] ?: PracticeTotals()) + result
                            }
                            prefs.savePracticeTotals(saved)
                            totals = saved
                            finishedTrial = compare
                            close()
                        }
                    }
                }
            }
            Action(stringResource(R.string.practice_discard)) { close() }
        }
    }

    if (reset) {
        AlertDialog(
            onDismissRequest = { reset = false },
            title = { Text(stringResource(R.string.practice_reset)) },
            text = { Text(stringResource(R.string.practice_reset_note)) },
            confirmButton = {
                TextButton(onClick = {
                    prefs.edit().clear().apply()
                    totals = emptyMap()
                    finishedTrial = false
                    reset = false
                }) { Text(stringResource(R.string.practice_reset_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { reset = false }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }
    changeSetting?.let { enable ->
        AlertDialog(
            onDismissRequest = { changeSetting = null },
            title = { Text(stringResource(if (enable) R.string.practice_enable else R.string.practice_disable)) },
            text = { Text(stringResource(R.string.practice_setting_note)) },
            confirmButton = {
                TextButton(onClick = {
                    typing.adaptiveTouch = enable
                    applied = enable
                    changeSetting = null
                }) { Text(stringResource(if (enable) R.string.practice_turn_on else R.string.practice_turn_off)) }
            },
            dismissButton = {
                TextButton(onClick = { changeSetting = null }) { Text(stringResource(R.string.practice_keep_settings)) }
            },
        )
    }
}

@Composable
private fun PracticeKeys(
    target: String,
    swipe: Boolean,
    turn: Int,
    read: (KeyPoint, Boolean, Long, Long) -> Unit,
    directTap: (Char) -> Unit,
) {
    val onRead by rememberUpdatedState(read)
    BoxWithConstraints(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(12.dp))
            .pointerInput(turn, target, swipe) {
                fun point(p: Offset) = KeyPoint(
                    p.x.toDouble() / size.width * PracticeBoardGeometry.WIDTH,
                    p.y.toDouble() / size.height * PracticeBoardGeometry.HEIGHT,
                )
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val first = point(down.position)
                    val path = if (swipe) PracticeBoardGeometry.swipe(target, first) else null
                    var dragged = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (change.isConsumed || event.changes.any { it.id != down.id && it.pressed }) break
                        val travel = (change.position - down.position).getDistance()
                        if (!swipe && travel > viewConfiguration.touchSlop) break
                        if (swipe && travel > viewConfiguration.touchSlop) dragged = true
                        val next = point(change.position)
                        if (!change.pressed) {
                            change.consume()
                            onRead(first, dragged && path?.finish(next) == true, down.uptimeMillis, change.uptimeMillis)
                            break
                        }
                        if (dragged) change.consume()
                        path?.move(next)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val keyWidth = maxWidth / 10
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            for (row in PracticeBoardGeometry.rows) {
                Row {
                    for (char in row) {
                        val highlighted = target.length == 1 && target[0] == char
                        val access = if (swipe) Modifier else Modifier.semantics(mergeDescendants = true) {
                            role = Role.Button
                            onClick { directTap(char); true }
                        }.focusable()
                        Box(Modifier.width(keyWidth).height(52.dp).then(access).padding(2.dp)
                            .background(if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(6.dp)),
                            contentAlignment = Alignment.Center) {
                            Label(char.uppercaseChar().toString(), size = 14, inverted = highlighted)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun practiceTrackLabel(track: PracticeTrack): String = stringResource(when (track) {
    PracticeTrack.Tap -> R.string.practice_baseline_tap
    PracticeTrack.AdaptedTap -> R.string.practice_adapted_tap
    PracticeTrack.Swipe -> R.string.practice_baseline_swipe
    PracticeTrack.AdaptedSwipe -> R.string.practice_adapted_swipe
})

@Composable
private fun PracticeResults(totals: Map<String, PracticeTotals>) {
    if (totals.isEmpty()) return

    Card {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Label(stringResource(R.string.practice_totals), weight = FontWeight.SemiBold, mod = Modifier.semantics { heading() })
            for ((title, prefix) in listOf(R.string.practice_compare to "", R.string.practice_drill_totals to "drill_")) {
                val tracks = PracticeTrack.entries.filter { totals.containsKey(prefix + it.name) }
                if (tracks.isEmpty()) continue
                Label(stringResource(title), size = 14, weight = FontWeight.SemiBold, mod = Modifier.semantics { heading() })
                for (track in tracks) {
                    val total = totals.getValue(prefix + track.name)
                    Column {
                        Label(practiceTrackLabel(track), weight = FontWeight.Medium)
                        Label(stringResource(R.string.practice_metrics, total.wpm, total.accuracy,
                            total.errors, total.corrections, total.skipped, total.rounds),
                            size = 13, muted = true, lines = Int.MAX_VALUE)
                    }
                }
            }
            Label(stringResource(R.string.practice_metrics_note), size = 13, muted = true, lines = Int.MAX_VALUE)
        }
    }
}

private fun SharedPreferences.practiceTotals(): Map<String, PracticeTotals> = buildMap {
    for (prefix in listOf("", "drill_")) for (track in PracticeTrack.entries) {
        val key = prefix + track.name
        fun read(field: String) = getLong("$key.$field", 0)
        val rounds = read("rounds")
        if (rounds == 0L) continue
        put(key, PracticeTotals(rounds, read("targets"), read("firstTry"), read("errors"), read("corrections"),
            read("skipped"), read("characters"), read("milliseconds")))
    }
}

private fun SharedPreferences.savePracticeTotals(totals: Map<String, PracticeTotals>) {
    val editor = edit()
    for ((key, total) in totals) {
        editor.putLong("$key.rounds", total.rounds)
            .putLong("$key.targets", total.targets)
            .putLong("$key.firstTry", total.firstTry)
            .putLong("$key.errors", total.errors)
            .putLong("$key.corrections", total.corrections)
            .putLong("$key.skipped", total.skipped)
            .putLong("$key.characters", total.characters)
            .putLong("$key.milliseconds", total.milliseconds)
    }
    editor.apply()
}
