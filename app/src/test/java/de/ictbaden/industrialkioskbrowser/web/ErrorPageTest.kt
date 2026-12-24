package de.ictbaden.industrialkioskbrowser.web

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ictbaden.industrialkioskbrowser.R
import de.ictbaden.industrialkioskbrowser.config.ConfigStore
import de.ictbaden.industrialkioskbrowser.config.ErrorPageSettings
import de.ictbaden.industrialkioskbrowser.config.KeyboardSettings
import de.ictbaden.industrialkioskbrowser.config.Profile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.time.Duration

/** Reloading on the error page means the page that failed, however it is asked for. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ErrorPageTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private lateinit var browser: ActivityController<BrowserActivity>
    private lateinit var webView: WebView
    private val client get() = shadowOf(webView).webViewClient

    @Before
    fun setUp() {
        ConfigStore.reset()
        File(context.filesDir, "config.json").delete()
        ShadowDialog.reset()
        val profile = Profile(
            id = "wms", name = "WMS", startUrl = START,
            errorPages = ErrorPageSettings(showHttpErrors = true),
            keyboard = KeyboardSettings(backKey = "{NAVIGATE-REFRESH}"),
        )
        ConfigStore.get(context).update { it.upsert(profile) }
        open(savedState = null)
    }

    @Test
    fun `the menu reloads the page that failed`() {
        for (action in listOf(R.string.action_reload, R.string.action_clear_cache)) {
            fail()
            tap(action)
            assertReloaded(FAILED)
        }
    }

    @Test
    fun `the reload key loads the page that failed`() {
        fail()
        browser.get().onBackPressedDispatcher.onBackPressed() // {NAVIGATE-REFRESH}
        idle()
        assertReloaded(FAILED)
    }

    @Test
    fun `a page that is there is reloaded as before`() {
        webView.loadUrl(FAILED)
        tap(R.string.action_reload)
        assertEquals(1, shadowOf(webView).reloadInvocations)
        tap(R.string.action_clear_cache)
        assertEquals(2, shadowOf(webView).reloadInvocations)
        assertTrue(shadowOf(webView).wasClearCacheCalled())
    }

    @Test
    fun `a history entry with a data address is the error page, too`() {
        // Some WebView versions report the error page like this.
        fail()
        webView.loadUrl("data:text/html;charset=utf-8;base64,")
        shadowOf(webView).pushEntryToHistory("data:text/html;charset=utf-8;base64,")
        tap(R.string.action_reload)
        assertReloaded(FAILED)
    }

    @Test
    fun `try again works on the error page only`() {
        // A frame, or a page that calls the address of the button by itself.
        webView.loadUrl(START)
        for (mainFrame in listOf(false, true)) assertTrue(client.shouldOverrideUrlLoading(webView, request(StatusPage.RETRY_URL, mainFrame)))
        assertEquals(0, shadowOf(webView).reloadInvocations)
        assertEquals(START, shadowOf(webView).lastLoadedUrl)

        fail()
        assertTrue(client.shouldOverrideUrlLoading(webView, request(StatusPage.RETRY_URL, mainFrame = false)))
        assertEquals(START, shadowOf(webView).lastLoadedUrl)
        assertTrue(client.shouldOverrideUrlLoading(webView, request("ebrowser://retry", mainFrame = true)))
        assertReloaded(FAILED)
    }

    @Test
    fun `the page that failed is loaded again when the screen is created again`() {
        // A new font size, for example. The WebView restores the entry of the error page, but a white page with it.
        for (entry in listOf(StatusPage.BASE_URL, "data:text/html;charset=utf-8;base64,")) {
            fail()
            shadowOf(webView).pushEntryToHistory(entry)
            recreate()
            assertReloaded(FAILED)
        }
    }

    @Test
    fun `a page that is there comes back from the history when the screen is created again`() {
        fail()
        webView.loadUrl(OTHER)
        shadowOf(webView).pushEntryToHistory(OTHER)
        recreate()
        assertEquals("the address that failed before is history", OTHER, webView.url)
    }

    @Test
    fun `without a known address the start page is loaded`() {
        // The state of a version that did not save the address.
        webView.loadDataWithBaseURL(StatusPage.BASE_URL, "", null, null, StatusPage.BASE_URL)
        shadowOf(webView).pushEntryToHistory(StatusPage.BASE_URL)
        recreate()
        assertReloaded(START)
    }

    private fun open(savedState: Bundle?) {
        val intent = Intent(context, BrowserActivity::class.java).putExtra(BrowserActivity.EXTRA_PROFILE_ID, "wms")
        browser = Robolectric.buildActivity(BrowserActivity::class.java, intent)
        if (savedState == null) browser.setup() else browser.create(savedState).start().restoreInstanceState(savedState).resume().visible()
        webView = browser.get().findViewById<ViewGroup>(R.id.webContainer).getChildAt(0) as WebView
        idle()
    }

    private fun recreate() {
        val state = Bundle()
        browser.saveInstanceState(state).pause().stop().destroy()
        open(state)
    }

    /** The server answers with an error, the browser shows its own page instead. */
    private fun fail() {
        val answer = WebResourceResponse("text/html", "utf-8", 503, "Service Unavailable", emptyMap(), null)
        client.onReceivedHttpError(webView, request(FAILED, mainFrame = true), answer)
        assertEquals(StatusPage.BASE_URL, webView.url)
        assertNotNull(shadowOf(webView).lastLoadDataWithBaseURL)
    }

    private fun assertReloaded(url: String) {
        assertEquals(url, shadowOf(webView).lastLoadedUrl)
        assertEquals(url, webView.url)
        assertEquals("reload() only shows the error page again", 0, shadowOf(webView).reloadInvocations)
    }

    private fun tap(@StringRes title: Int) {
        browser.get().showMenu()
        idle()
        val label = context.getString(title)
        var view = views(ShadowDialog.getLatestDialog().window!!.decorView).first { it is TextView && it.text.toString() == label }
        while (!view.hasOnClickListeners()) view = view.parent as View
        view.performClick()
        idle()
    }

    private fun views(view: View): List<View> =
        listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))

    private fun request(url: String, mainFrame: Boolean) = object : WebResourceRequest {
        override fun getUrl(): Uri = Uri.parse(url)
        override fun isForMainFrame() = mainFrame
        override fun isRedirect() = false
        override fun hasGesture() = false
        override fun getMethod() = "GET"
        override fun getRequestHeaders() = emptyMap<String, String>()
    }

    private companion object {
        const val START = "https://wms.example.com/app"
        const val FAILED = "https://wms.example.com/pick/7"
        const val OTHER = "https://wms.example.com/pick/8"
    }
}
