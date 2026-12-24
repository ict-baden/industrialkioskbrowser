package de.ictbaden.industrialkioskbrowser.web

import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ictbaden.industrialkioskbrowser.R
import de.ictbaden.industrialkioskbrowser.config.ConfigStore
import de.ictbaden.industrialkioskbrowser.config.Profile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration

/** `clearCacheOnStart` and `clearCookiesOnStart`: the start page waits until the old data is gone. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class BrowsingDataTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val original = BrowsingData.deleteAll

    /** Open deletions of everything; calling one reports that the data is gone. */
    private val deletions = mutableListOf<() -> Unit>()

    @Before
    fun setUp() {
        ConfigStore.reset()
        File(context.filesDir, "config.json").delete()
        BrowsingData.deleteAll = { { done -> deletions += done } }
    }

    @After
    fun tearDown() {
        BrowsingData.deleteAll = original
    }

    @Test
    fun `with both switches everything is deleted before the start page loads`() {
        val browser = open(cache = true, cookies = true)
        assertEquals(1, deletions.size)
        assertNull(loaded(browser))
        browser.get().showMenu() // Start page in the menu, pressed out of impatience
        assertNull(loaded(browser))
        deletions.single()()
        idle(1)
        assertEquals(START, loaded(browser))

        // The time limit must not load it a second time, and a late answer neither.
        web(browser).loadUrl("https://wms.example.com/next")
        idle(BrowsingData.TIMEOUT_MS)
        deletions.single()()
        assertEquals("https://wms.example.com/next", loaded(browser))
    }

    @Test
    fun `a WebView that does not answer cannot keep the start page away`() {
        val browser = open(cache = true, cookies = true)
        idle(BrowsingData.TIMEOUT_MS - 100)
        assertNull(loaded(browser))
        idle(100)
        assertEquals(START, loaded(browser))
    }

    @Test
    fun `a session that was closed meanwhile loads nothing any more`() {
        val browser = open(cache = true, cookies = true)
        val webView = web(browser)
        browser.pause().stop().destroy()
        deletions.single()()
        assertNull(shadowOf(webView).lastLoadedUrl)
    }

    @Test
    fun `one switch alone leaves the other data alone`() {
        CookieManager.getInstance().setCookie(START, "sid=1")
        val cache = open(cache = true, cookies = false)
        assertEquals(START, loaded(cache))
        assertTrue(shadowOf(web(cache)).wasClearCacheCalled())
        assertEquals("sid=1", CookieManager.getInstance().getCookie(START))

        val cookies = open(cache = false, cookies = true)
        assertFalse(shadowOf(web(cookies)).wasClearCacheCalled())
        assertNull(CookieManager.getInstance().getCookie(START))
        assertEquals(START, loaded(cookies))
        assertTrue(deletions.isEmpty())
    }

    @Test
    fun `an older WebView deletes cache and cookies as before`() {
        BrowsingData.deleteAll = { null }
        CookieManager.getInstance().setCookie(START, "sid=1")
        val browser = open(cache = true, cookies = true)
        assertTrue(shadowOf(web(browser)).wasClearCacheCalled())
        assertNull(CookieManager.getInstance().getCookie(START))
        assertEquals(START, loaded(browser))
    }

    private fun open(cache: Boolean, cookies: Boolean): ActivityController<BrowserActivity> {
        val profile = Profile(id = "shared", name = "Shared", startUrl = START, clearCacheOnStart = cache, clearCookiesOnStart = cookies)
        ConfigStore.get(context).update { it.upsert(profile) }
        val intent = Intent(context, BrowserActivity::class.java).putExtra(BrowserActivity.EXTRA_PROFILE_ID, profile.id)
        return Robolectric.buildActivity(BrowserActivity::class.java, intent).setup().also { idle(1) }
    }

    private fun web(browser: ActivityController<BrowserActivity>) =
        browser.get().findViewById<ViewGroup>(R.id.webContainer).getChildAt(0) as WebView

    private fun loaded(browser: ActivityController<BrowserActivity>): String? = shadowOf(web(browser)).lastLoadedUrl

    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private companion object {
        const val START = "https://wms.example.com/app"
    }
}
