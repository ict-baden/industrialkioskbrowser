package de.ictbaden.industrialkioskbrowser.web

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ictbaden.industrialkioskbrowser.R
import de.ictbaden.industrialkioskbrowser.admin.AdminActivity
import de.ictbaden.industrialkioskbrowser.admin.ProfileSettingsActivity
import de.ictbaden.industrialkioskbrowser.config.ConfigStore
import de.ictbaden.industrialkioskbrowser.config.HotkeyAction
import de.ictbaden.industrialkioskbrowser.config.IdleSettings
import de.ictbaden.industrialkioskbrowser.config.KeyboardSettings
import de.ictbaden.industrialkioskbrowser.config.Profile
import de.ictbaden.industrialkioskbrowser.config.ScanQueueSettings
import de.ictbaden.industrialkioskbrowser.config.ScannerSettings
import de.ictbaden.industrialkioskbrowser.scanner.CameraScanActivity
import de.ictbaden.industrialkioskbrowser.scanner.ScanResult
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.shadows.ShadowToast
import java.io.File
import java.time.Duration
import kotlin.concurrent.thread

/** Robolectric has no WebView provider to read the answer of the file chooser. */
@Implements(WebChromeClient.FileChooserParams::class)
class ChosenFiles {
    companion object {
        @JvmStatic
        @Implementation
        fun parseResult(resultCode: Int, data: Intent?): Array<Uri>? = null
    }
}

/** `idle` in the browser: ten minutes, the last thirty seconds of them with a notice. The rules are in [IdlePolicyTest]. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class IdleBrowserTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val original = BrowsingData.deleteAll

    /** Open deletions of everything; calling one reports that the data is gone. */
    private val deletions = mutableListOf<() -> Unit>()

    @Before
    fun setUp() {
        ConfigStore.reset()
        File(context.filesDir, "config.json").delete()
        IdleClock.reset()
        ShadowDialog.reset()
        BrowsingData.deleteAll = { { done -> deletions += done } }
    }

    @After
    fun tearDown() {
        BrowsingData.deleteAll = original
        IdleClock.reset()
    }

    @Test
    fun `without the block nothing ever happens`() {
        configure(IdleSettings())
        val browser = open()
        browser.get().onUserInteraction()
        idle(minutes = 24 * 60)
        assertNull(ShadowDialog.getLatestDialog())
        assertFalse(browser.get().isFinishing)
    }

    @Test
    fun `a countdown, then a new session`() {
        configure()
        val browser = open()
        browser.get().onUserInteraction()
        idle(minutes = 9, seconds = 29)
        assertNull(notice())
        idle(seconds = 1)
        assertNotice(seconds = 30)
        idle(seconds = 10)
        assertNotice(seconds = 20)
        idle(seconds = 19)
        assertNotice(seconds = 1)
        assertFalse(browser.get().isFinishing)
        idle(seconds = 1)
        assertNull(notice())
        assertReset(browser)
        assertTrue("the old page must not write anything back", shadowOf(web(browser)).wasDestroyCalled())
        // Android ends the old screen afterwards.
        browser.pause().stop().destroy()
    }

    @Test
    fun `every use starts the time again`() {
        configure()
        val browser = open()
        val activity = browser.get()
        pageLoaded(browser)
        val uses = listOf(
            { activity.onUserInteraction() },
            { activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_F5)).let { } }, // a hotkey
            {
                activity.onScan(scan("4711"))
                shadowOf(web(browser)).lastEvaluatedJavascriptCallback!!.onReceiveValue("\"handled\"") // nothing waits any more
            },
            { activity.onWindowFocusChanged(false).also { activity.onWindowFocusChanged(true) } }, // a dialog was closed
            { type(browser) },
        )
        for (use in uses) {
            use()
            idle(minutes = 9)
        }
        assertNull(notice())
        idle(seconds = 30)
        assertNotice(seconds = 30)
    }

    @Test
    fun `the time also runs when the first use comes from the on-screen keyboard`() {
        configure()
        val browser = open()
        pageLoaded(browser)
        type(browser) // into a field that had the focus from the start: nobody has touched the page
        idle(seconds = 5)
        browser.get().onUserInteraction()
        idle(minutes = 9, seconds = 29)
        assertNull(notice())
        idle(seconds = 1)
        assertNotice(seconds = 30)
        type(browser)
        idle(seconds = 1)
        assertNull(notice())
        idle(minutes = 10)
        assertReset(browser)
    }

    @Test
    fun `whatever answers the notice keeps the session`() {
        configure()
        val browser = open()
        val activity = browser.get()
        pageLoaded(browser)
        activity.onUserInteraction()
        val answers = listOf<(AlertDialog) -> Unit>(
            { it.getButton(AlertDialog.BUTTON_POSITIVE).performClick() },
            { it.onBackPressed() },
            { it.cancel() }, // a tap next to it
            { it.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_1)) },
            { activity.onScan(scan("4711")) },
        )
        for (answer in answers) {
            idle(minutes = 9, seconds = 45)
            assertNotice(seconds = 15)
            answer(notice()!!)
            idle(seconds = 1)
            assertNull(notice())
            idle(minutes = 9, seconds = 28)
            assertNull(notice())
            activity.onUserInteraction()
        }
        assertFalse(activity.isFinishing)
        assertTrue("the scan goes to the page", shadowOf(web(browser)).lastEvaluatedJavascript.contains("\"data\":\"4711\""))
    }

    @Test
    fun `a waiting scan and a page that is saving hold the session`() {
        configure(IdleSettings(minutes = 1, warnSeconds = 30))
        val browser = open()
        // The page does not get ready: the scan waits, up to two minutes here.
        browser.get().onScan(scan("4711"))
        idle(seconds = 59)
        assertNull(notice())
        idle(seconds = 2)
        assertFalse(browser.get().isFinishing)

        // busy() alone, long after the last use.
        pageLoaded(browser)
        idle(seconds = 1)
        shadowOf(web(browser)).lastEvaluatedJavascriptCallback!!.onReceiveValue("\"handled\"")
        browser.get().onUserInteraction()
        idle(seconds = 25)
        browser.get().pageBusy(30_000)
        idle(seconds = 34) // without busy() the notice would be there for 29 seconds
        assertNull(notice())
        browser.get().pageReady()
        idle(seconds = 1, ms = 500)
        assertNotice(seconds = 30)
        idle(seconds = 30)
        assertReset(browser)
    }

    @Test
    fun `a device nobody touches is reset once`() {
        configure()
        val old = open()
        old.get().onUserInteraction()
        idle(minutes = 10)
        val next = shadowOf(old.get()).nextStartedActivity
        val browser = open(next)
        // Android calls this on a screen that starts another one, and this one is still there for a moment.
        old.get().onUserInteraction()
        old.pause().stop().destroy()
        idle(minutes = 24 * 60)
        assertFalse(browser.get().isFinishing)
        assertNull(notice())
        // A sign-in the start page asks for by itself opens a dialog; only closing it is a use.
        browser.get().onWindowFocusChanged(false)
        idle(minutes = 24 * 60)
        assertFalse(browser.get().isFinishing)

        browser.get().onUserInteraction()
        idle(minutes = 10)
        assertReset(browser)
    }

    @Test
    fun `after a long sleep the session is new without a countdown`() {
        configure()
        val browser = open()
        browser.get().onUserInteraction()
        browser.pause()
        ShadowSystemClock.simulateDeepSleep(Duration.ofMinutes(5))
        browser.resume()
        assertFalse(browser.get().isFinishing)
        // The clock of the scan queue stands still in the sleep, so the page still counts as busy afterwards.
        browser.get().pageBusy(120_000)
        browser.pause()
        assertNull(notice())
        ShadowSystemClock.simulateDeepSleep(Duration.ofMinutes(5))
        browser.resume()
        assertNull(notice())
        assertReset(browser)
    }

    @Test
    fun `the countdown ends with the screen, not the time`() {
        configure()
        val browser = open()
        browser.get().onUserInteraction()
        idle(minutes = 9, seconds = 40)
        assertNotice(seconds = 20)
        browser.pause()
        idle(seconds = 10)
        assertNull(notice())
        browser.resume()
        assertNotice(seconds = 10)
        idle(seconds = 10)
        assertReset(browser)
    }

    @Test
    fun `with clearData the next session starts without the data of the last one`() {
        configure(IdleSettings(minutes = 10, clearData = true))
        val old = openCleared()
        old.get().onUserInteraction()
        idle(minutes = 10)
        val browser = open(shadowOf(old.get()).nextStartedActivity)
        assertNull(shadowOf(web(browser)).lastLoadedUrl)
        deletions.single()()
        assertEquals(START, shadowOf(web(browser)).lastLoadedUrl)

        // Somebody signs in; a new configuration then restarts the session and must not sign him out.
        assertFalse(browser.get().intent.hasExtra(BrowserActivity.EXTRA_IDLE_RESET))
    }

    @Test
    fun `without clearData the data stays`() {
        configure(IdleSettings(minutes = 10))
        val old = open()
        old.get().onUserInteraction()
        idle(minutes = 10)
        val browser = open(shadowOf(old.get()).nextStartedActivity)
        assertEquals(START, shadowOf(web(browser)).lastLoadedUrl)
        assertTrue(deletions.isEmpty())
    }

    @Test
    fun `a session opened after the time is over starts without the old data, too`() {
        configure(IdleSettings(minutes = 10, clearData = true))
        val first = openCleared()
        first.get().onUserInteraction()
        first.pause().stop().destroy() // back to the profile list
        idle(minutes = 5)
        val second = open()
        assertTrue("in time everything is still there", deletions.isEmpty())
        second.get().onUserInteraction()
        second.pause().stop().destroy()
        idle(minutes = 30)
        val browser = open()
        assertFalse("one start is enough", browser.get().isFinishing)
        assertEquals(1, deletions.size)
        deletions.single()()
        idle(minutes = 60)
        assertFalse(browser.get().isFinishing)
    }

    @Test
    fun `after a start of the app nobody knows the last user, so his data goes`() {
        configure(IdleSettings(minutes = 10, clearData = true))
        val first = openCleared()
        first.get().onUserInteraction()
        first.pause().stop().destroy()
        idle(minutes = 1)
        IdleClock.reset() // battery changed, update of the app, "Force stop"
        val browser = open()
        assertNull("the start page waits until the data is gone", shadowOf(web(browser)).lastLoadedUrl)
        deletions.single()()
        assertEquals(START, shadowOf(web(browser)).lastLoadedUrl)
        deletions.clear()

        // A new configuration goes on with the same user, also one that has just brought the setting.
        browser.get().onUserInteraction()
        assertTrue(restartedByConfig(browser, IdleSettings(minutes = 20, clearData = true)).isEmpty())
        IdleClock.reset()
        configure(IdleSettings(minutes = 10))
        val without = open()
        assertTrue("without clearData nothing is deleted", deletions.isEmpty())
        without.get().onUserInteraction()
        assertTrue(restartedByConfig(without, IdleSettings(minutes = 10, clearData = true)).isEmpty())
    }

    @Test
    fun `a page that crashes signs nobody out`() {
        configure(IdleSettings(minutes = 10, clearData = true))
        val browser = openCleared()
        browser.get().onUserInteraction()
        IdleClock.open(IdlePolicy(IdleSettings(minutes = 10)), knowsData = false) // a session brought back by Android
        shadowOf(web(browser)).webViewClient.onRenderProcessGone(web(browser), object : RenderProcessGoneDetail() {
            override fun didCrash() = true
            override fun rendererPriorityAtExit() = 0
        })
        open(shadowOf(browser.get()).nextStartedActivity)
        assertTrue(deletions.isEmpty())
    }

    /** What a session deletes that a new configuration has started again, and the next one from the profile list. */
    private fun restartedByConfig(browser: ActivityController<BrowserActivity>, idle: IdleSettings): List<() -> Unit> {
        configure(idle)
        idle(seconds = 0)
        assertTrue(browser.get().isFinishing)
        val next = shadowOf(browser.get()).nextStartedActivity
        browser.pause().stop().destroy()
        open(next).pause().stop().destroy()
        open().pause().stop().destroy()
        return deletions
    }

    @Test
    fun `a profile without idle in between does not save the data of the last user`() {
        configure(IdleSettings(minutes = 10, clearData = true))
        ConfigStore.get(context).update { it.upsert(Profile(id = "other", name = "Other", startUrl = START)) }
        val first = openCleared()
        first.get().onUserInteraction()
        first.pause().stop().destroy()
        idle(minutes = 30)
        val other = open(intent().putExtra(BrowserActivity.EXTRA_PROFILE_ID, "other"))
        other.get().onUserInteraction()
        other.pause().stop().destroy()
        assertTrue(deletions.isEmpty())
        idle(minutes = 1)
        open()
        assertEquals(1, deletions.size)
    }

    @Test
    fun `whoever opens a session in time has all of it`() {
        configure()
        val first = open()
        first.get().onUserInteraction()
        first.pause().stop().destroy() // back to the profile list
        idle(minutes = 9, seconds = 50)
        val browser = open()
        assertNull(notice())
        idle(minutes = 9, seconds = 29)
        assertNull(notice())
        idle(seconds = 1, ms = 100)
        assertNotNull(notice())
        assertFalse(browser.get().isFinishing)
    }

    @Test
    fun `a session Android brings back knows how long nobody was there`() {
        configure(IdleSettings(minutes = 10, clearData = true))
        val first = openCleared()
        first.get().onUserInteraction()
        web(first).loadUrl("https://wms.example.com/pick/7")
        shadowOf(web(first)).pushEntryToHistory("https://wms.example.com/pick/7")
        val state = Bundle()
        first.pause().stop().saveInstanceState(state).destroy()
        for ((minutes, over) in listOf(5L to false, 6L to true)) {
            IdleClock.reset() // the process is gone
            idle(minutes = minutes)
            IdleClock.touchAbove() // the settings were above the browser, Android brings them back first
            val browser = Robolectric.buildActivity(BrowserActivity::class.java, intent()).create(state).start().restoreInstanceState(state).resume().visible()
            assertEquals(if (over) 1 else 0, deletions.size)
            assertFalse(browser.get().isFinishing)
            if (!over) assertEquals("https://wms.example.com/pick/7", web(browser).url)
        }
    }

    @Test
    fun `time in the settings is no time without use`() {
        configure()
        val browser = open()
        browser.get().onUserInteraction()
        browser.pause()
        idle(minutes = 9)
        Robolectric.buildActivity(AdminActivity::class.java).setup().get().onUserInteraction()
        idle(minutes = 9)
        browser.resume()
        assertFalse(browser.get().isFinishing)
    }

    @Test
    fun `whoever finds the settings or the camera open starts with a new session`() {
        configure()
        shadowOf(context as Application).grantPermissions(Manifest.permission.CAMERA)
        val profile = Intent().putExtra("profile", "shared")
        for (screen in listOf(AdminActivity::class.java, ProfileSettingsActivity::class.java, CameraScanActivity::class.java)) {
            val browser = open()
            browser.get().onUserInteraction()
            browser.pause()
            val above = Robolectric.buildActivity(screen, profile).create()
            above.get().onUserInteraction()
            idle(minutes = 9, seconds = 59)
            assertFalse(IdleClock.isOver)
            idle(seconds = 1)
            above.get().onUserInteraction() // the tap on "back"
            above.destroy()
            browser.resume()
            assertReset(browser)
        }
    }

    @Test
    fun `a scan of the camera that was left open does not go into the old session`() {
        configure()
        val browser = open()
        pageLoaded(browser)
        browser.get().onUserInteraction()
        idle(seconds = 1)
        browser.pause()
        browser.get().onScan(scan("4711"))
        assertTrue(shadowOf(web(browser)).lastEvaluatedJavascript.contains("4711"))
        shadowOf(web(browser)).lastEvaluatedJavascriptCallback!!.onReceiveValue("\"handled\"")
        idle(minutes = 9)
        assertFalse(IdleClock.isOver)
        idle(minutes = 1)
        browser.get().onScan(scan("4712"))
        assertFalse(shadowOf(web(browser)).lastEvaluatedJavascript.contains("4712"))
        val toast = ShadowToast.getTextOfLatestToast()
        assertTrue(toast, toast.contains("4712") && toast.contains(ErrorCodes.SCAN_QUEUE_CLOSED))
        browser.resume()
        assertReset(browser)
    }

    @Test
    @Config(shadows = [ChosenFiles::class])
    fun `only a chosen file is a use after the time is over`() {
        configure()
        for (chosen in listOf(true, false)) {
            val browser = open()
            browser.get().onUserInteraction()
            val chooser = Intent(Intent.ACTION_GET_CONTENT)
            shadowOf(web(browser)).webChromeClient!!.onShowFileChooser(web(browser), {}, object : WebChromeClient.FileChooserParams() {
                override fun getMode() = MODE_OPEN
                override fun getAcceptTypes() = emptyArray<String>()
                override fun isCaptureEnabled() = false
                override fun getTitle() = null
                override fun getFilenameHint() = null
                override fun createIntent() = chooser
            })
            browser.pause()
            idle(minutes = 12)
            val result = if (chosen) Activity.RESULT_OK else Activity.RESULT_CANCELED
            shadowOf(browser.get()).receiveResult(shadowOf(browser.get()).nextStartedActivity, result, Intent())
            browser.resume()
            if (chosen) assertFalse(browser.get().isFinishing) else assertReset(browser)
            if (chosen) browser.pause().stop().destroy()
        }
    }

    private fun configure(idle: IdleSettings = IdleSettings(minutes = 10, warnSeconds = 30)) {
        val profile = Profile(
            id = "shared", name = "Shared", startUrl = START, idle = idle, allowFileUpload = true,
            keyboard = KeyboardSettings(hotkeys = mapOf(HotkeyAction.RELOAD.key to "F5")),
            scanner = ScannerSettings(queue = ScanQueueSettings(timeoutMs = 120_000)),
        )
        ConfigStore.get(context).update { it.upsert(profile) }
    }

    private fun intent() = Intent(context, BrowserActivity::class.java).putExtra(BrowserActivity.EXTRA_PROFILE_ID, "shared")

    private fun open(intent: Intent = intent()): ActivityController<BrowserActivity> =
        Robolectric.buildActivity(BrowserActivity::class.java, intent).setup().also {
            web(it)
            idle(seconds = 0)
        }

    /** The first session after the start of the app. It deletes what is there, and that is done here. */
    private fun openCleared() = open().also {
        deletions.single()()
        deletions.clear()
    }

    /** As the on-screen keyboard does it, on the thread of its own. */
    private fun type(browser: ActivityController<BrowserActivity>) {
        val connection = KioskWebView.typing(BaseInputConnection(View(context), true), (web(browser) as KioskWebView).onTyped!!)
        thread { connection.commitText("a", 1) }.join()
        idle(seconds = 0)
    }

    /** Remembered, because a reset takes it out of the screen. */
    private fun web(browser: ActivityController<BrowserActivity>) = webViews.getOrPut(browser.get()) {
        browser.get().findViewById<ViewGroup>(R.id.webContainer).getChildAt(0) as WebView
    }
    private val webViews = mutableMapOf<BrowserActivity, WebView>()

    private fun pageLoaded(browser: ActivityController<BrowserActivity>) {
        val webView = web(browser)
        val client = shadowOf(webView).webViewClient
        client.onPageStarted(webView, START, null)
        client.onPageFinished(webView, START)
        shadowOf(webView).lastEvaluatedJavascriptCallback!!.onReceiveValue(JSONObject.quote("[]"))
    }

    /** The notice on screen, `null` when there is none. */
    private fun notice(): AlertDialog? = (ShadowDialog.getLatestDialog() as? AlertDialog)?.takeIf { it.isShowing }

    private fun assertNotice(seconds: Int) {
        val dialog = notice()
        assertNotNull("no notice", dialog)
        val text = context.resources.getQuantityString(R.plurals.idle_message, seconds, seconds)
        assertEquals(text, dialog!!.findViewById<TextView>(android.R.id.message)!!.text.toString())
    }

    private fun assertReset(browser: ActivityController<BrowserActivity>) {
        assertTrue(browser.get().isFinishing)
        val next = shadowOf(browser.get()).nextStartedActivity
        assertEquals(BrowserActivity::class.java.name, next.component?.className)
        assertEquals("shared", next.getStringExtra(BrowserActivity.EXTRA_PROFILE_ID))
        assertTrue(next.getBooleanExtra(BrowserActivity.EXTRA_IDLE_RESET, false))
        assertNull(shadowOf(browser.get()).nextStartedActivity)
        assertNull(IdleClock.lastUse)
    }

    private fun scan(data: String) = ScanResult(data, "CODE128", "test", 0)

    private fun idle(minutes: Long = 0, seconds: Long = 0, ms: Long = 0) =
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis((minutes * 60 + seconds) * 1_000 + ms))

    private companion object {
        const val START = "https://wms.example.com/app"
    }
}
