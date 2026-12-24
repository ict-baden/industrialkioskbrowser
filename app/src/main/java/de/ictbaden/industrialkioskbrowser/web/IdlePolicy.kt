package de.ictbaden.industrialkioskbrowser.web

import android.os.SystemClock
import androidx.annotation.VisibleForTesting
import de.ictbaden.industrialkioskbrowser.config.IdleSettings

/**
 * When somebody last used the app. One for the whole app, because the camera and the settings lie above the
 * browser. In `SystemClock.elapsedRealtime()`, which goes on while the device sleeps.
 */
object IdleClock {
    /** `null`: nobody has used the app since it was started or since the last reset – there is nothing to reset. */
    var lastUse: Long? = null
        private set

    /** The rules of the session that was opened last. */
    private var policy: IdlePolicy? = null

    /**
     * What web pages have stored on the device belongs to whoever [lastUse] is about. Not so in a new process:
     * nobody knows how long the app was gone and who has come since.
     */
    var knowsData = false
        private set

    /** Nobody has used the session that was opened last for too long, whatever screen is in front now. */
    val isOver: Boolean get() = policy?.isOver(SystemClock.elapsedRealtime(), lastUse) == true

    /** The session with these rules starts. */
    fun open(policy: IdlePolicy, knowsData: Boolean) {
        this.policy = policy
        this.knowsData = knowsData
    }

    fun touch() {
        lastUse = SystemClock.elapsedRealtime()
    }

    /**
     * A use of a screen above the browser. Once the time is over it stays over: the tap that leaves such a screen is
     * the first one of the next user, and the browser below must not go on with the session of the last one. The same
     * when Android has ended the app in the meantime: the browser brings its time along when it comes back ([restore]).
     */
    fun touchAbove() {
        if (policy != null && !isOver) touch()
    }

    fun clear() {
        lastUse = null
        knowsData = false
    }

    /** As after a start of the app. */
    @VisibleForTesting
    internal fun reset() {
        clear()
        policy = null
    }

    /** Android ended the app in the background and brings the browser back, with the session in it. */
    fun restore(time: Long) {
        if (lastUse == null && time <= SystemClock.elapsedRealtime()) lastUse = time
    }
}

/** Decides what the time without use means (`idle`); no Android in here, [BrowserActivity] brings the times and does the rest. */
class IdlePolicy(settings: IdleSettings) {

    sealed interface Step {
        /** Nothing to do; look again in [ms], or not before the next use. */
        data class Wait(val ms: Long?) : Step

        /** The time is up, but scans wait or the page is saving: it starts again. */
        data object Working : Step

        /** Tell that the page resets in [seconds]; look again in [ms]. */
        data class Warn(val seconds: Int, val ms: Long) : Step

        data object Reset : Step
    }

    private val limitMs = settings.minutes * 60_000L

    /** At most half of the time, otherwise the notice would be there right after every use. */
    private val noticeMs = minOf(settings.warnSeconds * 1_000L, limitMs / 2)

    val isOn: Boolean get() = limitMs > 0

    /** Without a notice: for a device that comes back from sleep, and for a session that only starts now. */
    fun isOver(now: Long, lastUse: Long?): Boolean = isOn && lastUse != null && now - lastUse >= limitMs

    fun check(now: Long, lastUse: Long?, working: Boolean): Step {
        if (!isOn || lastUse == null) return Step.Wait(null)
        val left = limitMs - (now - lastUse)
        return when {
            left > noticeMs -> Step.Wait(left - noticeMs)
            working -> Step.Working
            left <= 0 -> Step.Reset
            else -> {
                val seconds = ((left + 999) / 1_000).toInt()
                Step.Warn(seconds, left - (seconds - 1) * 1_000L)
            }
        }
    }
}
