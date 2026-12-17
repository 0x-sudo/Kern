package ly.anoma.hex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsNavigationTest {
    @Test fun labPickersReturnToTheirSearchableGroup() {
        for (picker in listOf(Page.KeyColors, Page.HoldDelays, Page.Holds, Page.Sounds)) {
            val group = picker.parent
            assertEquals(Page.Labs, group.parent)
            assertTrue(group.keywords.isNotBlank())
        }
    }
}
