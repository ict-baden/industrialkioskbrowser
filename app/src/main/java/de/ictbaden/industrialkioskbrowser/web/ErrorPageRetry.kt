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
 * The aim is an answer, not a page: a download, a sign-in dialog or an answer without content leaves the error page on
 * screen, and asking again would download, ask or book once more ([stop], [pageFinished]).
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

    /** How often the page was asked for from this error page, by whomever, without anything coming of it so far. */
    private var loads = 0

    /** The error page appears. */
    fun failed(reload: Reload) {
        if (!loading) attempts = 0
        cancel()
        loading = false
        loads = 0
        this.reload = reload
        failedAt = SystemClock.uptimeMillis()
        next()
    }

    /** Someone asked for the page ("Try again", *Reload*). It is loaded without a check, and its failure is news. */
    fun asked() {
        cancel()
        loading = false
        attempts = 0
        started()
    }

    /**
     * Another page was asked for: nothing may pull the user back. Or the server has answered with something that
     * is no page, a download or the question who is there.
     */
    fun stop() {
        cancel()
        loading = false
        loads = 0
        reload = Reload.NEVER
    }

    /**
     * Loading is over; [failed] comes before that. [withoutPage]: the error page is still there, because the answer has
     * no content (HTTP 204) or somebody stopped it.
     */
    fun pageFinished(withoutPage: Boolean) {
        when {
            !withoutPage -> loading = false
            loads == 1 -> stop()
            // With more than one this is an older load, broken off by the one on its way.
        }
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

    /**
     * The page is asked for. A server that takes the connection and never answers gets a second chance, once per error
     * page. Late, because a slow one must be able to finish.
     */
    private fun started() {
        if (loads++ == 0 && reload == Reload.WHEN_SERVER_ANSWERS) handler.postDelayed(attemptNow, LOAD_LIMIT_MS)
    }

    private fun attempt() {
        val url = host.retryUrl() ?: return
        if (reload != Reload.WHEN_SERVER_ANSWERS) {
            Log.i(TAG, "Network is available again, loading the page once more")
            started()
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
                started()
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
