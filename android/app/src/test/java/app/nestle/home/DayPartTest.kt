package app.nestle.home

import app.nestle.home.ui.DayPart
import org.junit.Assert.assertEquals
import org.junit.Test

class DayPartTest {
    @Test fun theDayIsSplitAtFiveNoonFiveAndNine() {
        val parts = listOf(0, 4, 5, 11, 12, 16, 17, 20, 21, 23).map(DayPart::at)
        assertEquals(
            listOf(
                DayPart.Night, DayPart.Night, DayPart.Morning, DayPart.Morning, DayPart.Afternoon,
                DayPart.Afternoon, DayPart.Evening, DayPart.Evening, DayPart.Night, DayPart.Night,
            ),
            parts,
        )
    }
}
