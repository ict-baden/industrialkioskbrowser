package de.ictbaden.industrialkioskbrowser.web

import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Looper
import android.view.ViewGroup
import android.webkit.FakeWebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ictbaden.industrialkioskbrowser.R
import de.ictbaden.industrialkioskbrowser.config.AppConfig
import de.ictbaden.industrialkioskbrowser.config.ConfigStore
import de.ictbaden.industrialkioskbrowser.config.ErrorPageSettings
import de.ictbaden.industrialkioskbrowser.config.Profile
import de.ictbaden.industrialkioskbrowser.config.Resource
import de.ictbaden.industrialkioskbrowser.config.SoundSettings
import de.ictbaden.industrialkioskbrowser.web.Reachability.Answer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowWebView
import java.io.File
import java.time.Duration

/** Remembers every address that was loaded, not only the last one. */
@Implements(WebView::class)
class RecordingWebView : ShadowWebView() {
    @Implementation
    override fun loadUrl(url: String) {
        loaded += url
        super.loadUrl(url)
    }

    companion object {
        val loaded = mutableListOf<String>()
    }
}

/** `errorPages.autoRetry`: the page behind a connection error comes back without a tap. The check of the server is played by hand. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], shadows = [RecordingWebView::class])
class ErrorPageRetryTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val original = Reachability.check
    private lateinit var browser: ActivityController<BrowserActivity>
    private lateinit var webView: WebView
    private val client get() = shadowOf(webView).webViewClient

    private val checked = mutableListOf<String>()
    private var answer = Answer.NO
    private var tones = 0

    @Before
    fun setUp() {
        ConfigStore.reset()
        File(context.filesDir, "config.json").delete()
        RecordingWebView.loaded.clear()
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(300, 10) }
        ShadowMediaPlayer.setCreateListener { _: MediaPlayer, _: ShadowMediaPlayer -> tones++ }
        Reachability.check = { url, onAnswer ->
            checked += url
            onAnswer(answer)
        }
    }

    @After
    fun tearDown() {
        Reachability.check = original
    }

    @Test
    fun `the page is loaded once the server answers, and not before`() {
        open()
        fail()
        for (seconds in listOf(5, 10, 20, 40, 60, 60)) {
            val before = checked.size
            idle(seconds * 1000L - 1)
            assertEquals("after $seconds s", before, checked.size)
            idle(1)
            assertEquals("after $seconds s", before + 1, checked.size)
        }
        assertEquals(setOf(FAILED), checked.toSet())
        assertEquals("the error page stays without a flicker", emptyList<String>(), loaded())

        answer = Answer.YES
        idle(60_000)
        assertEquals(listOf(FAILED), loaded())
        pageLoaded()
        idle(600_000)
        assertEquals(listOf(FAILED), loaded())
        assertEquals("one tone for the error, none for the waiting", 1, tones)
    }

    @Test
    fun `a try that fails is no news, and the pauses keep growing`() {
        open()
        fail()
        answer = Answer.YES
        idle(5_000)
        assertEquals(1, loaded().size)
        fail()
        idle(9_999)
        assertEquals(1, loaded().size)
        idle(1)
        assertEquals(2, loaded().size)
        fail()
        assertEquals(1, tones)

        // Someone taps "Try again": the answer belongs to him.
        client.shouldOverrideUrlLoading(webView, request(StatusPage.RETRY_URL))
        assertEquals(3, loaded().size)
        fail()
        assertEquals(2, tones)
        idle(5_000)
        assertEquals(4, loaded().size)
    }

    @Test
    fun `nothing happens while the browser is not in front`() {
        open()
        fail()
        browser.pause()
        answer = Answer.YES
        idle(600_000)
        assertEquals(emptyList<String>(), checked)
        fail() // a page that was on its way when the screen went off
        idle(600_000)
        assertEquals(emptyList<String>(), checked)
        browser.resume()
        idle(5_000)
        assertEquals(listOf(FAILED), loaded())
    }

    @Test
    fun `an answer that comes too late is ignored`() {
        val answers = mutableListOf<(Answer) -> Unit>()
        Reachability.check = { _, onAnswer -> answers += onAnswer }
        open()
        fail()
        idle(5_000)
        browser.pause().resume()
        answers.single()(Answer.YES)
        assertEquals(emptyList<String>(), loaded())
        idle(5_000)
        answers.last()(Answer.YES)
        assertEquals(listOf(FAILED), loaded())
    }

    @Test
    fun `certificate, HTTP and other lasting errors are never tried by themselves`() {
        open(ErrorPageSettings(showHttpErrors = true))
        answer = Answer.YES
        val failures = listOf(
            { fail(WebViewClient.ERROR_FAILED_SSL_HANDSHAKE) },
            { fail(WebViewClient.ERROR_REDIRECT_LOOP) },
            { http(503) },
            { http(404) },
        )
        for (failure in failures) {
            failure()
            assertFalse(shown().contains(context.getString(R.string.error_auto_retry)))
            idle(600_000)
        }
        assertEquals(emptyList<String>(), checked)
        assertEquals(emptyList<String>(), loaded())
    }

    @Test
    fun `a server whose application is still starting is tried again`() {
        // Without showHttpErrors: the page of the reverse proxy would stay on the device until someone taps.
        open()
        http(503)
        assertFalse("asked for by a user, it is shown as before", BackNavigation.isStatusPage(webView.url))

        fail()
        answer = Answer.YES
        idle(5_000)
        http(503)
        assertTrue(BackNavigation.isStatusPage(webView.url))
        assertTrue(shown().contains(context.getString(R.string.error_auto_retry)))
        idle(10_000)
        assertEquals(2, loaded().size)
        // Any other answer is the page.
        http(500)
        assertFalse(BackNavigation.isStatusPage(webView.url))
        assertEquals(1, tones)
    }

    @Test
    fun `switched off, a new network loads the page once, as before`() {
        open(ErrorPageSettings(autoRetry = false))
        fail()
        assertFalse(shown().contains(context.getString(R.string.error_auto_retry)))
        idle(600_000)
        assertEquals(emptyList<String>(), loaded())
        network()
        idle(1_500)
        assertEquals(listOf(FAILED), loaded())
        fail()
        assertEquals(2, tones)
        idle(600_000)
        assertEquals(1, loaded().size)
        assertEquals(emptyList<String>(), checked)
    }

    @Test
    fun `a new network is tried at once and goes on from there`() {
        open()
        fail()
        idle(75_000) // now waiting for a minute
        val before = checked.size
        network()
        idle(1_500)
        assertEquals(before + 1, checked.size)
        // The first try came too early (no DNS yet): this is where 1.0.1 gave up.
        idle(5_000)
        assertEquals(before + 2, checked.size)
        answer = Answer.YES
        idle(10_000)
        assertEquals(listOf(FAILED), loaded())
    }

    @Test
    fun `behind a proxy the page itself is loaded, once a minute`() {
        answer = Answer.UNKNOWN
        open()
        fail()
        idle(59_999)
        assertEquals(0, loaded().size)
        idle(1)
        assertEquals(1, loaded().size)
        fail()
        idle(59_999)
        assertEquals(1, loaded().size)
        idle(1)
        assertEquals(2, loaded().size)
    }

    @Test
    fun `a server that takes the connection and does not answer gets another chance`() {
        open()
        fail()
        shadowOf(webView).pushEntryToHistory(StatusPage.BASE_URL) // still on screen while the page is on its way
        answer = Answer.YES
        idle(5_000)
        idle(ErrorPageRetry.LOAD_LIMIT_MS - 1)
        assertEquals("a slow page must be able to finish", 1, loaded().size)
        idle(1)
        assertEquals(2, loaded().size)
    }

    @Test
    fun `whoever wants another page is not pulled back`() {
        open()
        answer = Answer.YES
        fail()
        client.shouldInterceptRequest(webView, request("https://wms.example.com/slow")) // "Back", a link of an own template
        idle(600_000)
        assertEquals(emptyList<String>(), loaded())

        // The page that failed itself does not count as another one, with or without the part after the #.
        fail()
        client.shouldInterceptRequest(webView, request("$FAILED#top"))
        idle(5_000)
        assertEquals(listOf(FAILED), loaded())
    }

    @Test
    fun `the error page says that it loads again, own templates can`() {
        open()
        fail()
        assertTrue(shown().contains("<p class=\"auto\">${context.getString(R.string.error_auto_retry)}</p>"))
        open(ErrorPageSettings(template = "<b>{{title}}</b><i>{{AUTO}}</i>"))
        fail()
        assertTrue(shown().endsWith("<i>${context.getString(R.string.error_auto_retry)}</i>"))
    }

    private fun open(errorPages: ErrorPageSettings = ErrorPageSettings()) {
        val profile = Profile(id = "wms", name = "WMS", startUrl = START, errorPages = errorPages, sounds = SoundSettings(error = "res:error.wav"))
        ConfigStore.get(context).update { AppConfig(profiles = listOf(profile), resources = mapOf("error.wav" to Resource(byteArrayOf(1), isText = false))) }
        val intent = Intent(context, BrowserActivity::class.java).putExtra(BrowserActivity.EXTRA_PROFILE_ID, "wms")
        browser = Robolectric.buildActivity(BrowserActivity::class.java, intent).setup()
        webView = browser.get().findViewById<ViewGroup>(R.id.webContainer).getChildAt(0) as WebView
        idle(1)
    }

    /** As the WebView reports a page it could not load: the error, then the end of loading. */
    private fun fail(error: Int = WebViewClient.ERROR_CONNECT) {
        client.onReceivedError(webView, request(FAILED), FakeWebResourceError(error, "net::ERR_CONNECTION_REFUSED"))
        client.onPageFinished(webView, FAILED)
        assertTrue(BackNavigation.isStatusPage(webView.url))
    }

    /** The server answers with an error page of its own. */
    private fun http(status: Int) {
        webView.loadUrl(ANSWERED)
        client.onReceivedHttpError(webView, request(FAILED), WebResourceResponse("text/html", "utf-8", status, "Reason", emptyMap(), null))
        client.onPageFinished(webView, FAILED)
    }

    private fun pageLoaded() {
        client.onPageStarted(webView, FAILED, null)
        client.onPageFinished(webView, FAILED)
    }

    private fun network() {
        val connectivity = shadowOf(context.getSystemService(ConnectivityManager::class.java))
        assertEquals(1, connectivity.networkCallbacks.size)
        connectivity.networkCallbacks.single().onAvailable(ShadowNetwork.newInstance(7))
    }

    /** Every load of the page that failed, the error pages in between left out. */
    private fun loaded(): List<String> = RecordingWebView.loaded.filter { it == FAILED }

    private fun shown(): String = shadowOf(webView).lastLoadDataWithBaseURL.data

    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun request(url: String) = object : WebResourceRequest {
        override fun getUrl(): Uri = Uri.parse(url)
        override fun isForMainFrame() = true
        override fun isRedirect() = false
        override fun hasGesture() = false
        override fun getMethod() = "GET"
        override fun getRequestHeaders() = emptyMap<String, String>()
    }

    private companion object {
        const val START = "https://wms.example.com/app"
        const val FAILED = "https://wms.example.com/pick/7"

        /** Only so that the shadow WebView shows no status page any more. */
        const val ANSWERED = "https://wms.example.com/answered"
    }
}
