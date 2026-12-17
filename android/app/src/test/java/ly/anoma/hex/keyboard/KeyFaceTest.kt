package ly.anoma.hex.keyboard

import org.junit.Assert.assertArrayEquals
import org.junit.Test

class KeyFaceTest {
    @Test fun rowEndsRoundOnlyTheirOutsideCorners() {
        val radii = FloatArray(8)
        groupedRadii(radii, 20f, 1f, left = true, right = false, space = false, pressed = 0f)
        assertArrayEquals(floatArrayOf(16f, 16f, 4.5f, 4.5f, 4.5f, 4.5f, 16f, 16f), radii, 0f)
        groupedRadii(radii, 20f, 1f, left = false, right = true, space = false, pressed = 0f)
        assertArrayEquals(floatArrayOf(4.5f, 4.5f, 16f, 16f, 16f, 16f, 4.5f, 4.5f), radii, 0f)
    }

    @Test fun spaceIsAPillAndPressPullsAllCornersTogether() {
        val radii = FloatArray(8)
        groupedRadii(radii, 20f, 2f, left = false, right = false, space = true, pressed = 0f)
        assertArrayEquals(FloatArray(8) { 20f }, radii, 0f)
        groupedRadii(radii, 20f, 2f, left = false, right = false, space = true, pressed = 0.5f)
        assertArrayEquals(FloatArray(8) { 15f }, radii, 0f)
        groupedRadii(radii, 20f, 2f, left = false, right = false, space = true, pressed = 1f)
        assertArrayEquals(FloatArray(8) { 10f }, radii, 0f)
    }

    @Test fun narrowKeyNeverExceedsItsCornerLimit() {
        val radii = FloatArray(8)
        groupedRadii(radii, 3f, 2f, left = true, right = true, space = false, pressed = 0.5f)
        assertArrayEquals(FloatArray(8) { 3f }, radii, 0f)
    }
}
