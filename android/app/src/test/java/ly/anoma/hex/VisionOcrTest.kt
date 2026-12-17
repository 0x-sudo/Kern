package ly.anoma.hex

import org.junit.Assert.assertEquals
import org.junit.Test

class VisionOcrTest {
    @Test fun boundsDecodeSizeWithoutUpscalingOrLosingASide() {
        assertEquals(800 to 600, visionImageSize(800, 600))
        assertEquals(2400 to 1200, visionImageSize(4800, 2400))
        assertEquals(1200 to 2400, visionImageSize(2400, 4800))
        assertEquals(1 to 2400, visionImageSize(1, Int.MAX_VALUE))
    }
}
