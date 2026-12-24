package de.ictbaden.industrialkioskbrowser.web

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.view.ViewGroup
import android.webkit.PermissionRequest
import android.webkit.WebResourceRequest
import android.webkit.WebView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ictbaden.industrialkioskbrowser.R
import de.ictbaden.industrialkioskbrowser.config.AppConfig
import de.ictbaden.industrialkioskbrowser.config.ConfigStore
import de.ictbaden.industrialkioskbrowser.config.Injection
import de.ictbaden.industrialkioskbrowser.config.InjectionTiming
import de.ictbaden.industrialkioskbrowser.config.Profile
import de.ictbaden.industrialkioskbrowser.scanner.ScanResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration

/** What a page outside the allow list gets when it comes up anyway, and which pages may use the camera. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class AllowListBrowserTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private lateinit var activity: BrowserActivity
    private lateinit var webView: WebView
    private val client get() = shadowOf(webView).webViewClient

    @Before
    fun setUp() {
        ConfigStore.reset()
        File(context.filesDir, "config.json").delete()
    }

    @Test
    fun `a page of another host that got past the navigation checks is replaced by the error page`() {
        // A form answered with 307: the WebView sends it on without asking, onPageStarted is the first sign.
        open(allowList = listOf("wms.example.com"))
        activity.onScan(ScanResult("4711", "CODE128", "test", 0))
        client.onPageStarted(webView, FOREIGN, null)
        idle()

        val shown = shadowOf(webView).lastLoadDataWithBaseURL
        assertEquals(StatusPage.BASE_URL, shown.baseUrl)
        assertTrue(shown.data.contains(ErrorCodes.PAGE_NOT_ALLOWED))
        assertTrue(shown.data.contains(context.getString(R.string.page_not_allowed, "evil.example")))
        // Neither the waiting scan nor a new one goes to that page.
        assertEquals(0, activity.scansPending)
        activity.onScan(ScanResult("4712", "CODE128", "test", 0))
        assertEquals(1, activity.scansPending)
        // "Try again" starts over, the address of the other host is refused anyway.
        client.shouldOverrideUrlLoading(webView, retry())
        assertEquals(START, shadowOf(webView).lastLoadedUrl)
    }

    @Test
    fun `no injection runs on such a page once it has loaded`() {
        open(allowList = listOf("wms.example.com"), injections = listOf(Injection(timing = InjectionTiming.PAGE_LOADED, js = "1")))
        client.onPageStarted(webView, FOREIGN, null)
        val before = shadowOf(webView).lastEvaluatedJavascript
        client.onPageFinished(webView, FOREIGN)
        assertEquals(before, shadowOf(webView).lastEvaluatedJavascript)
        client.onPageFinished(webView, START)
        assertNotEquals(before, shadowOf(webView).lastEvaluatedJavascript)
    }

    @Test
    fun `allowed pages, the error page and a missing allow list are left alone`() {
        open(allowList = listOf("wms.example.com"))
        for (url in listOf(START, "https://a.wms.example.com/x", StatusPage.BASE_URL, "data:text/html,x", "about:blank", AppConfig.DEMO_URL)) {
            client.onPageStarted(webView, url, null)
            idle()
            assertNull(url, shadowOf(webView).lastLoadDataWithBaseURL)
        }

        open(allowList = emptyList())
        client.onPageStarted(webView, FOREIGN, null)
        idle()
        assertNull(shadowOf(webView).lastLoadDataWithBaseURL)
    }

    @Test
    fun `without an allow list only the host of the start URL gets the camera`() {
        open(allowList = emptyList())
        assertEquals("denied", camera("https://evil.example/"))
        assertEquals("granted", camera("https://wms.example.com/"))
        assertEquals("granted", camera("https://wms.example.com:8443/"))
        assertEquals("granted", camera("https://scan.wms.example.com/"))
        assertEquals("denied", camera("https://example.com/"))
    }

    @Test
    fun `with an allow list its hosts get the camera`() {
        open(allowList = listOf("scan.example.org"))
        assertEquals("granted", camera("https://scan.example.org/"))
        assertEquals("granted", camera("https://wms.example.com/"))
        assertEquals("denied", camera("https://evil.example/"))
    }

    private fun open(allowList: List<String>, injections: List<Injection> = emptyList()) {
        shadowOf(context as Application).grantPermissions(Manifest.permission.CAMERA)
        val profile = Profile(id = "wms", name = "WMS", startUrl = START, allowList = allowList, injections = injections)
        ConfigStore.get(context).update { it.upsert(profile) }
        val intent = Intent(context, BrowserActivity::class.java).putExtra(BrowserActivity.EXTRA_PROFILE_ID, profile.id)
        activity = Robolectric.buildActivity(BrowserActivity::class.java, intent).setup().get()
        webView = activity.findViewById<ViewGroup>(R.id.webContainer).getChildAt(0) as WebView
    }

    private fun camera(origin: String): String {
        var answer = "none"
        shadowOf(webView).webChromeClient.onPermissionRequest(object : PermissionRequest() {
            override fun getOrigin(): Uri = Uri.parse(origin)
            override fun getResources() = arrayOf(RESOURCE_VIDEO_CAPTURE)
            override fun grant(resources: Array<String>) {
                answer = "granted"
            }

            override fun deny() {
                answer = "denied"
            }
        })
        return answer
    }

    private fun retry() = object : WebResourceRequest {
        override fun getUrl(): Uri = Uri.parse(StatusPage.RETRY_URL)
        override fun isForMainFrame() = true
        override fun isRedirect() = false
        override fun hasGesture() = true
        override fun getMethod() = "GET"
        override fun getRequestHeaders() = emptyMap<String, String>()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))

    private companion object {
        const val START = "https://wms.example.com/app"
        const val FOREIGN = "https://evil.example/landed"
    }
}
