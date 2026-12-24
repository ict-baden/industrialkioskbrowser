package de.ictbaden.industrialkioskbrowser.web

import android.os.Handler
import android.os.Looper
import androidx.annotation.VisibleForTesting
import androidx.annotation.WorkerThread
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.Socket
import java.net.URI
import java.net.UnknownHostException
import kotlin.concurrent.thread

/**
 * Whether the server of an address takes connections: a TCP connection that is closed right away. Nothing is
 * sent, so there is no request without the cookies of the session and nothing the page could notice.
 */
object Reachability {
    enum class Answer {
        YES,
        NO,

        /** Behind a proxy (only the proxy can reach the server), or an address only the WebView understands. */
        UNKNOWN,
    }

    private const val TIMEOUT_MS = 5_000
    private const val MAX_ADDRESSES = 4

    /** Answers on the main thread. Replaced in tests. */
    @VisibleForTesting
    internal var check: (url: String, onAnswer: (Answer) -> Unit) -> Unit = ::checkInBackground

    private fun checkInBackground(url: String, onAnswer: (Answer) -> Unit) {
        val handler = Handler(Looper.getMainLooper())
        thread(name = "reachability") {
            val answer = ask(url)
            handler.post { onAnswer(answer) }
        }
    }

    @WorkerThread
    internal fun ask(url: String): Answer {
        val address = UrlPolicy.parse(url) ?: return Answer.UNKNOWN
        val host = if (address.host.contains(':')) "[${address.host}]" else address.host
        try {
            val proxies = ProxySelector.getDefault()?.select(URI("${address.scheme}://$host:${address.port}/")).orEmpty()
            if (proxies.any { it.type() != Proxy.Type.DIRECT }) return Answer.UNKNOWN
            // The WebView tries every address of a server, too: IPv6 may be in the DNS and lead nowhere.
            val addresses = InetAddress.getAllByName(address.host).take(MAX_ADDRESSES)
            return if (addresses.any { connects(it, address.port) }) Answer.YES else Answer.NO
        } catch (_: UnknownHostException) {
            return Answer.NO
        } catch (_: Exception) {
            return Answer.UNKNOWN
        }
    }

    private fun connects(ip: InetAddress, port: Int): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(ip, port), TIMEOUT_MS) }
        true
    } catch (_: IOException) {
        false
    }
}
