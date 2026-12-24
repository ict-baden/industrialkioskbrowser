package de.ictbaden.industrialkioskbrowser.web

import org.junit.Assert.assertEquals
import org.junit.Test

class BackPressCounterTest {

    private var now = 0L
    private val counter = BackPressCounter(presses = 5, windowMs = 3_000) { now }

    private fun press(times: Int, everyMs: Long) = List(times) {
        now += everyMs
        counter.pressed()
    }

    @Test
    fun `the fifth press in a row opens the menu, the first four do not`() {
        assertEquals(listOf(false, false, false, false, true), press(5, everyMs = 300))
    }

    @Test
    fun `slow presses never count as a series`() {
        assertEquals(List(20) { false }, press(20, everyMs = 750))
    }

    @Test
    fun `after the menu the count starts over`() {
        press(5, everyMs = 100)
        assertEquals(listOf(false, false, false, false, true), press(5, everyMs = 100))
    }

    @Test
    fun `a pause in between drops the presses before it`() {
        press(4, everyMs = 100)
        now += 3_000
        assertEquals(listOf(false, false, false, false, true), press(5, everyMs = 100))
    }
}
