package de.ictbaden.industrialkioskbrowser.web

import de.ictbaden.industrialkioskbrowser.config.IdleSettings
import de.ictbaden.industrialkioskbrowser.web.IdlePolicy.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IdlePolicyTest {

    private val policy = IdlePolicy(IdleSettings(minutes = 10, warnSeconds = 15))

    /** [seconds] after the last use, which was some time after the start of the device. */
    private fun IdlePolicy.after(seconds: Double, working: Boolean = false) = check(LAST + (seconds * 1000).toLong(), LAST, working)

    @Test
    fun `switched off it never does anything`() {
        val off = IdlePolicy(IdleSettings())
        assertFalse(off.isOn)
        assertEquals(Step.Wait(null), off.after(1_000_000.0))
        assertFalse(off.isOver(Long.MAX_VALUE, LAST))
    }

    @Test
    fun `first the notice, then the reset`() {
        assertEquals(Step.Wait(585_000), policy.after(0.0))
        assertEquals(Step.Wait(1), policy.after(584.999))
        assertEquals(Step.Warn(15, 1_000), policy.after(585.0))
        assertEquals(Step.Warn(15, 1), policy.after(585.999))
        assertEquals(Step.Warn(14, 1_000), policy.after(586.0))
        assertEquals(Step.Warn(1, 500), policy.after(599.5))
        assertEquals(Step.Reset, policy.after(600.0))
    }

    @Test
    fun `without a notice it resets right away`() {
        val silent = IdlePolicy(IdleSettings(minutes = 1, warnSeconds = 0))
        assertEquals(Step.Wait(1), silent.after(59.999))
        assertEquals(Step.Reset, silent.after(60.0))
    }

    @Test
    fun `a notice longer than the time leaves half of it to work`() {
        val short = IdlePolicy(IdleSettings(minutes = 1, warnSeconds = 120))
        assertEquals(Step.Wait(30_000), short.after(0.0))
        assertEquals(Step.Warn(30, 1_000), short.after(30.0))
    }

    @Test
    fun `while scans wait or the page saves nothing is reset`() {
        assertEquals(Step.Wait(585_000), policy.after(0.0, working = true))
        assertEquals(Step.Working, policy.after(585.0, working = true))
        assertEquals(Step.Working, policy.after(6_000.0, working = true))
    }

    @Test
    fun `after a long sleep the time is over without a notice`() {
        assertFalse(policy.isOver(LAST + 599_999, LAST))
        assertTrue(policy.isOver(LAST + 8 * 3_600_000, LAST))
        assertEquals(Step.Reset, policy.after(8 * 3_600.0))
    }

    @Test
    fun `without any use there is nothing to reset`() {
        assertEquals(Step.Wait(null), policy.check(LAST, null, working = false))
        assertFalse(policy.isOver(LAST, null))
    }

    private companion object {
        const val LAST = 86_400_000L
    }
}
