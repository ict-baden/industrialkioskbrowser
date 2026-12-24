package de.ictbaden.industrialkioskbrowser.web

import android.webkit.WebViewClient
import de.ictbaden.industrialkioskbrowser.web.NetworkRetry.Reload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkRetryTest {

    @Test
    fun `the pauses grow to one minute and stay there`() {
        assertEquals(listOf(5L, 10L, 20L, 40L, 60L, 60L), (0..5).map { NetworkRetry.delayMs(it) / 1000 })
        // After weeks without a server.
        assertEquals(60_000L, NetworkRetry.delayMs(Int.MAX_VALUE))
    }

    @Test
    fun `connection problems are tried again until the server answers`() {
        for (error in listOf(WebViewClient.ERROR_HOST_LOOKUP, WebViewClient.ERROR_CONNECT, WebViewClient.ERROR_TIMEOUT, WebViewClient.ERROR_IO, WebViewClient.ERROR_UNKNOWN)) {
            assertEquals("$error", Reload.WHEN_SERVER_ANSWERS, NetworkRetry.afterError(error))
        }
    }

    @Test
    fun `an error another try does not change is not`() {
        assertEquals(Reload.NEVER, NetworkRetry.afterError(WebViewClient.ERROR_FAILED_SSL_HANDSHAKE))
        for (error in listOf(WebViewClient.ERROR_REDIRECT_LOOP, WebViewClient.ERROR_BAD_URL, WebViewClient.ERROR_UNSUPPORTED_SCHEME, WebViewClient.ERROR_UNSAFE_RESOURCE)) {
            assertEquals("$error", Reload.WHEN_NETWORK_RETURNS, NetworkRetry.afterError(error))
        }
    }

    @Test
    fun `only the answers of a server that is still starting count as such`() {
        assertEquals(listOf(502, 503, 504), (400..599).filter(NetworkRetry::isStartingUp))
        assertTrue(NetworkRetry.isStartingUp(503))
        assertFalse(NetworkRetry.isStartingUp(500))
    }
}
