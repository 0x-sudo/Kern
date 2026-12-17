package ly.anoma.hex.keyboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessDwellTest {
    private val origin = DwellPoint(20f, 30f)

    @Test fun tremorWithinTouchSlopDoesNotCancelDwell() {
        assertFalse(origin.moved(DwellPoint(24f, 26f), slop = 4))
        assertTrue(origin.moved(DwellPoint(24f, 25f), slop = 4))
    }

    @Test fun firedHoverNeedsARealMoveToSelectAReplacementKey() {
        val hover = AccessHover(slop = 4)
        hover.fired(1, origin)
        hover.left(1)

        assertTrue(hover.blocked(2, DwellPoint(24f, 30f)))
        assertFalse(hover.blocked(2, DwellPoint(25f, 30f)))
    }

    @Test fun firedHoverDoesNotRepeatUntilThePointerLeavesTheKey() {
        val hover = AccessHover(slop = 4)
        val moved = DwellPoint(25f, 30f)
        hover.fired(1, origin)

        assertTrue(hover.blocked(1, moved))
        hover.left(1)
        assertFalse(hover.blocked(1, moved))
    }
}
