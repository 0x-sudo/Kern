package ly.anoma.hex.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReachGestureTest {
    @Test fun reachKeepsDockedBoardsOnTheirRespectiveSides() {
        val calibration = ReachCalibration(.7f, .025f, 0f)
        assertEquals(ReachBounds(10, 110, 0), ReachPreferences.bounds(ReachMode.Left, 400, 42, calibration, .5f))
        assertEquals(ReachBounds(110, 10, 0), ReachPreferences.bounds(ReachMode.Right, 400, 42, calibration, .5f))
        assertEquals(ReachBounds(0, 0, 0), ReachPreferences.bounds(ReachMode.Full, 400, 42, calibration, .5f))
        assertEquals(ReachBounds(12, 12, 42), ReachPreferences.bounds(ReachMode.Split, 400, 42, calibration, .5f))
    }

    @Test fun floatingBoardCanReachBothEdgesAndIsCappedOnTablets() {
        assertEquals(ReachBounds(0, 600, 0), ReachPreferences.bounds(ReachMode.Floating, 1000, 0, ReachCalibration(), 0f, 400))
        assertEquals(ReachBounds(600, 0, 0), ReachPreferences.bounds(ReachMode.Floating, 1000, 0, ReachCalibration(), 1f, 400))
    }

    @Test fun thumbPracticeKeepsOnTargetGeometryAndSuggestsAMoveForAnOffsetSpaceTap() {
        val taps = ReachCalibration.targets.copyOf()
        assertEquals(ReachCalibration(), ReachCalibration.from(taps, ReachMode.Left))
        taps[2] += .08f
        assertTrue(ReachCalibration.from(taps, ReachMode.Right).space > 0f)
    }

    @Test fun trackpadMovesAcrossLinesAndKeepsTheColumnAfterAShortLine() {
        val cursor = TrackpadCursor("abcd", "", "ef\nx\n12345", 4)
        assertTrue(cursor.move(0, 1, select = false, byWord = false))
        assertEquals(8, cursor.end)
        assertTrue(cursor.move(0, 1, select = true, byWord = false))
        assertEquals(8, cursor.start)
        assertEquals(13, cursor.end)
        assertTrue(cursor.move(-1, 0, select = true, byWord = true))
        assertEquals(8, cursor.start)
        assertEquals(9, cursor.end)
    }

    @Test fun sensitivityAndMotorFilteringChangeTheTravelRequiredForAStep() {
        val motion = TrackpadSteps(20f)
        motion.reset(0f, 0f)
        motion.move(10f, 10f, sensitivity = 1f, filtered = true)
        assertEquals(0, motion.horizontal)
        motion.move(0f, 0f, sensitivity = 1f, filtered = true)
        assertEquals(0, motion.vertical)
        motion.move(12f, -12f, sensitivity = 2f, filtered = false)
        assertEquals(1, motion.horizontal)
        assertEquals(-1, motion.vertical)
    }

    @Test fun verticalSlideRequiresTheTrackpadSetting() {
        val gesture = SpaceGesture(40f, 20f, 12f)
        gesture.down(100f, 100f, 0L)
        assertNull(gesture.move(100f, 55f, 240L))
        assertTrue(gesture.up())
        assertEquals(0, gesture.move(100f, 55f, 250L, twoDimensional = true))
        assertFalse(gesture.up())
    }

    @Test fun flicksRequireShortFastCardinalMovement() {
        assertEquals("up", FlickMotion.direction(4f, -17f, 110L, 9f, 26f))
        assertEquals("right", FlickMotion.direction(23f, 2f, 110L, 9f, 26f))
        assertNull(FlickMotion.direction(18f, 18f, 110L, 9f, 26f))
        assertNull(FlickMotion.direction(0f, -31f, 110L, 9f, 26f))
        assertNull(FlickMotion.direction(0f, -14f, 210L, 9f, 26f))
    }
}
