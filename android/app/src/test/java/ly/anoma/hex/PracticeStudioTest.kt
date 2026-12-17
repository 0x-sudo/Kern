package ly.anoma.hex

import ly.anoma.hex.typing.KeyPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PracticeStudioTest {
    @Test fun trialsUseTheSamePhrasesInBothConditionsAndSwapOrder() {
        for ((baseline, adaptive) in listOf(
            PracticeTrack.Tap to PracticeTrack.AdaptedTap,
            PracticeTrack.Swipe to PracticeTrack.AdaptedSwipe,
        )) {
            val rounds = practiceRounds.filter { it.track in listOf(baseline, adaptive) }
            assertEquals(listOf(baseline, adaptive, adaptive, baseline), rounds.map { it.track })
            assertEquals(rounds[0].phrase, rounds[1].phrase)
            assertEquals(rounds[2].phrase, rounds[3].phrase)
            assertTrue(rounds[0].phrase != rounds[2].phrase)
        }
    }

    @Test fun aMissThenRetryAndASkipKeepOnlyAggregateScores() {
        val score = PracticeScore(PracticeRound(PracticeTrack.Tap, "a b"))
        score.attempt(false, 1_000, 1_100)
        assertEquals("a", score.target)
        score.attempt(false, 1_400, 1_500)
        score.attempt(true, 2_000, 2_100)
        score.attempt(false, 3_000, 3_000, skip = true)
        score.attempt(true, 4_000, 4_000)
        score.attempt(true, 5_000, 5_000)
        assertNull(score.target)
        assertEquals(PracticeTotals(1, 3, 1, 3, 1, 1, 2, 3_000), score.totals)
        val doubled = score.totals + score.totals
        assertEquals(8.0, doubled.wpm, 0.001)
        assertEquals(100.0 / 3, doubled.accuracy, 0.001)
    }

    @Test fun calibrationChangesBoundaryOnlyForTheAdaptedCondition() {
        val calibration = PracticeCalibration()
        calibration.record(KeyPoint(9.5, 2.5))
        assertEquals('q', calibration.target)
        for (centre in PracticeBoardGeometry.centres) {
            calibration.record(KeyPoint(centre.x + .23, centre.y))
        }
        assertNull(calibration.target)
        val nearBoundary = KeyPoint(1.02, .5)
        assertEquals('w', PracticeBoardGeometry.readTap(nearBoundary, null))
        assertEquals('q', PracticeBoardGeometry.readTap(nearBoundary, calibration))
    }

    @Test fun guidedSwipeRequiresRightStartOrderedLettersAndRightEnd() {
        val a = key('a')
        val d = key('d')
        val f = key('f')
        val success = PracticeBoardGeometry.swipe("adf", a)
        assertTrue(success.finish(f)) // A sparse event crosses D between A and F.
        val wrongStart = PracticeBoardGeometry.swipe("adf", f)
        wrongStart.move(a)
        assertFalse(wrongStart.finish(f))
        val outOfOrder = PracticeBoardGeometry.swipe("adf", a)
        outOfOrder.move(key('q'))
        outOfOrder.move(key('r'))
        outOfOrder.move(f)
        assertFalse(outOfOrder.finish(f))
        val wrongEnd = PracticeBoardGeometry.swipe("adf", a)
        wrongEnd.move(d)
        wrongEnd.move(f)
        assertFalse(wrongEnd.finish(d))
    }

    private fun key(letter: Char) =
        PracticeBoardGeometry.centres[PracticeBoardGeometry.letters.indexOf(letter)]
}
