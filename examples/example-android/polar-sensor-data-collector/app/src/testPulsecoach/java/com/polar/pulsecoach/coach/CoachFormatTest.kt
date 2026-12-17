package com.polar.pulsecoach.coach

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class CoachFormatTest {
    private val savedLocale = Locale.getDefault()

    @After fun restoreLocale() = Locale.setDefault(savedLocale)

    @Test
    fun countUsesSingularForOne() {
        assertEquals("1 weigh-in", CoachFormat.count(1, "weigh-in"))
        assertEquals("0 goals", CoachFormat.count(0, "goal"))
        assertEquals("3 photo check-ins", CoachFormat.count(3, "photo check-in"))
    }

    @Test
    fun numbersFollowThePhoneLocale() {
        Locale.setDefault(Locale.GERMANY)
        assertEquals("70,5", CoachFormat.num(70.5f))
        assertEquals("±0,0", CoachFormat.signed(0.01f))
        assertEquals("−1,2", CoachFormat.signed(-1.2f))
        Locale.setDefault(Locale.US)
        assertEquals("70.5", CoachFormat.num(70.5f))
    }
}
