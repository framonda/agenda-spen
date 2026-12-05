package app.agendapapel

import app.agendapapel.recog.AmountParser
import app.agendapapel.recog.TimeParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ParsersTest {
    @Test fun horas() {
        assertEquals(15 * 60 + 30, TimeParser.parse("15:30"))
        assertEquals(15 * 60 + 30, TimeParser.parse("1530"))
        assertEquals(9 * 60 + 15, TimeParser.parse("9.15"))
        assertEquals(9 * 60, TimeParser.parse("9hs"))
        assertEquals(9 * 60, TimeParser.parse("9"))
        assertEquals(21 * 60, TimeParser.parse("9 pm"))
        assertEquals(10 * 60, TimeParser.parse("1O"))
        assertEquals(8 * 60 + 5, TimeParser.parse("8:05"))
        assertNull(TimeParser.parse("25:00"))
        assertNull(TimeParser.parse("médico"))
    }

    @Test fun montos() {
        assertEquals(12500.0, AmountParser.parse("12.500")!!, 0.001)
        assertEquals(1250.5, AmountParser.parse("1.250,50")!!, 0.001)
        assertEquals(300.0, AmountParser.parse("$300")!!, 0.001)
        assertEquals(-200.0, AmountParser.parse("-200")!!, 0.001)
        assertEquals(2.5, AmountParser.parse("2.5")!!, 0.001)
        assertNull(AmountParser.parse("pan"))
    }
}
