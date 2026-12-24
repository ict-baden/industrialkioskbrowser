package de.ictbaden.industrialkioskbrowser.web

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import de.ictbaden.industrialkioskbrowser.web.NetworkRetry.Reload

/**
 * Loads the page behind an error page again as soon as its server answers (`errorPages.autoRetry`): a device that
 * is only used with the scanner has nobody to tap "Try again".
 *
 * Before the page is loaded, [Reachability] looks whether the server takes a connection. So while the server is down
 * the error page does not flicker and the history does not grow. Where that check cannot tell (proxy), the page
 * itself is loaded, once a minute at most.
 *
 * Works while the browser is in front and the error page is on screen ([Host.retryUrl]). Main thread only.
 */
class ErrorPageRetry(private val host: Host) {

    interface Host {
        /** The address behind the error page on screen; `null` when there is none, or the browser is not in front. */
        fun retryUrl(): String?

        fun load(url: String)
    }

    private val handler = Handler(Looper.getMainLooper())
    private val attemptNow = Runnable(::attempt)
    private var reload = Reload.NEVER
    private var attempts = 0

    /** Changes with every new plan, so the answer of an older check is recognised and ignored. */
    private var plan = 0
    private var failedAt: Long? = null

    /** The load on its way was started here. When it fails, too, that is no news: no error tone, and the pauses keep growing. */
    var loading = false
        private set

    /** The error page appears. */
    fun failed(reload: Reload) {
        if (!loading) attempts = 0
        cancel()
        loading = false
        this.reload = reload
        failedAt = SystemClock.uptimeMillis()
        next()
    }

    /** Someone asked for the page ("Try again", *Reload*). It is loaded without a check, and its failure is news. */
    fun asked() {
        cancel()
        loading = false
        attempts = 0
        if (reload == Reload.WHEN_SERVER_ANSWERS) handler.postDelayed(attemptNow, LOAD_LIMIT_MS)
    }

    /** Another page was asked for: nothing may pull the user back. */
    fun stop() {
        cancel()
        loading = false
        reload = Reload.NEVER
    }

    /** A page has finished loading; [failed] comes before that. */
    fun pageFinished() {
        loading = false
    }

    fun resumed() {
        cancel()
        attempts = 0
        next()
    }

    fun paused() = cancel()

    /** Android also reports the network that is already there when the callback is registered. */
    fun networkAvailable() {
        if (reload == Reload.NEVER) return
        cancel()
        attempts = 0
        failedAt = null
        // A moment for DHCP and DNS.
        handler.postDelayed(attemptNow, NETWORK_DELAY_MS)
    }

    private fun next() {
        if (reload == Reload.WHEN_SERVER_ANSWERS) handler.postDelayed(attemptNow, NetworkRetry.delayMs(attempts++))
    }

    private fun cancel() {
        plan++
        handler.removeCallbacks(attemptNow)
    }

    private fun attempt() {
        val url = host.retryUrl() ?: return
        if (reload != Reload.WHEN_SERVER_ANSWERS) {
            Log.i(TAG, "Network is available again, loading the page once more")
            host.load(url)
            return
        }
        val current = plan
        Reachability.check(url) { answer ->
            if (current == plan && host.retryUrl() == url) answered(url, answer)
        }
    }

    private fun answered(url: String, answer: Reachability.Answer) {
        val wait = failedAt?.let { it + NetworkRetry.MAX_DELAY_MS - SystemClock.uptimeMillis() } ?: 0
        when {
            answer == Reachability.Answer.NO -> next()
            answer == Reachability.Answer.UNKNOWN && wait > 0 -> handler.postDelayed(attemptNow, wait)
            else -> {
                Log.i(TAG, "Loading the page behind the error page again")
                loading = true
                // A server that takes the connection and never answers. Long, because a slow one must be able to finish.
                handler.postDelayed(attemptNow, LOAD_LIMIT_MS)
                host.load(url)
            }
        }
    }

    companion object {
        private const val TAG = "ErrorPageRetry"
        private const val NETWORK_DELAY_MS = 1_500L
        internal const val LOAD_LIMIT_MS = 300_000L
    }
}
