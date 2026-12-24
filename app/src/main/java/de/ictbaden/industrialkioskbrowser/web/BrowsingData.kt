package de.ictbaden.industrialkioskbrowser.web

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.annotation.VisibleForTesting
import androidx.webkit.WebStorageCompat
import androidx.webkit.WebViewFeature

/**
 * Deletes what web pages have stored on the device (`clearCacheOnStart`, `clearCookiesOnStart`). All profiles share
 * one storage, so it always concerns all of them.
 *
 * Service workers and their caches (Cache Storage) only go when everything goes: the WebView has no call for them
 * alone, and older versions have none at all ([WebViewFeature.DELETE_BROWSING_DATA]).
 */
object BrowsingData {
    /** Nobody may wait in front of an empty screen because the WebView does not answer. */
    @VisibleForTesting
    internal const val TIMEOUT_MS = 5_000L
    private const val TAG = "BrowsingData"

    /** Deletes everything and reports when it is gone; `null` when this WebView cannot. Replaced in tests. */
    @VisibleForTesting
    internal var deleteAll: () -> ((done: () -> Unit) -> Unit)? = ::webViewDeleteAll

    /** Deletes the [cache] with the web storage, the [cookies], or both, then calls [onDone] once on the main thread. */
    fun clear(webView: WebView, cache: Boolean, cookies: Boolean, onDone: () -> Unit) {
        val handler = Handler(Looper.getMainLooper())
        var waiting = true
        fun finish() {
            if (!waiting) return
            waiting = false
            handler.removeCallbacksAndMessages(null)
            onDone()
        }
        if (cache) {
            webView.clearCache(true)
            WebStorage.getInstance().deleteAllData()
        }
        if (!cookies) {
            finish()
            return
        }
        handler.postDelayed({
            Log.w(TAG, "Deleting the browsing data takes too long, going on without waiting")
            finish()
        }, TIMEOUT_MS)
        val everything = if (cache) deleteAll() else null
        if (everything != null) everything(::finish) else CookieManager.getInstance().removeAllCookies { finish() }
    }

    @SuppressLint("RequiresFeature") // checked right here
    private fun webViewDeleteAll(): ((done: () -> Unit) -> Unit)? {
        val supported = runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA) }.getOrDefault(false)
        if (!supported) {
            Log.i(TAG, "This WebView cannot delete service workers and their caches")
            return null
        }
        return { done -> WebStorageCompat.deleteBrowsingData(WebStorage.getInstance(), Handler(Looper.getMainLooper())::post, done) }
    }
}
