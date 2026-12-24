package de.ictbaden.industrialkioskbrowser.web

import android.webkit.WebViewClient

/** Rules of [ErrorPageRetry]: which failed pages load again without being asked, and how long to wait in between. */
object NetworkRetry {

    enum class Reload {
        /** Certificate, HTTP error, address that is not allowed: another try gives the same result. */
        NEVER,

        /** Once per network: the device may have been in the wrong one. Everything with `errorPages.autoRetry` off. */
        WHEN_NETWORK_RETURNS,

        /** Again and again until the server answers. */
        WHEN_SERVER_ANSWERS,
    }

    private const val FIRST_DELAY_MS = 5_000L
    const val MAX_DELAY_MS = 60_000L

    /** 5, 10, 20, 40 seconds, then every minute. [attempt] counts from 0. */
    fun delayMs(attempt: Int): Long = if (attempt >= 4) MAX_DELAY_MS else FIRST_DELAY_MS shl maxOf(0, attempt)

    /** For an error code of `WebViewClient.onReceivedError`. */
    fun afterError(errorCode: Int): Reload = when (errorCode) {
        WebViewClient.ERROR_FAILED_SSL_HANDSHAKE -> Reload.NEVER
        // The server was there, or the address is wrong. A foreign Wi-Fi with a login page can look like this, too.
        WebViewClient.ERROR_REDIRECT_LOOP,
        WebViewClient.ERROR_UNSUPPORTED_SCHEME,
        WebViewClient.ERROR_BAD_URL,
        WebViewClient.ERROR_UNSUPPORTED_AUTH_SCHEME,
        WebViewClient.ERROR_AUTHENTICATION,
        WebViewClient.ERROR_FILE,
        WebViewClient.ERROR_FILE_NOT_FOUND,
        WebViewClient.ERROR_UNSAFE_RESOURCE,
        -> Reload.WHEN_NETWORK_RETURNS
        else -> Reload.WHEN_SERVER_ANSWERS
    }

    /** Bad gateway, unavailable, gateway timeout: the server takes connections again, the application behind it is still starting. */
    fun isStartingUp(statusCode: Int): Boolean = statusCode in 502..504
}
