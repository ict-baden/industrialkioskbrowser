package de.ictbaden.industrialkioskbrowser.web

/**
 * The way to the menu that no page and no `keyboard.backKey` can block: [presses] times "back" within [windowMs].
 * A web app that adds a history entry again on every "back" would otherwise keep the menu – and with it the
 * settings – out of reach in a kiosk without toolbar.
 */
class BackPressCounter(private val presses: Int, private val windowMs: Long, private val clock: () -> Long) {
    private val times = ArrayDeque<Long>()

    /** Counts one press; `true` for the last one of a series, which then starts over. */
    fun pressed(): Boolean {
        val now = clock()
        times.addLast(now)
        while (times.first() <= now - windowMs) times.removeFirst()
        if (times.size < presses) return false
        times.clear()
        return true
    }
}
