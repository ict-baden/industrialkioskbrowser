package de.ictbaden.industrialkioskbrowser.web

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ictbaden.industrialkioskbrowser.R
import de.ictbaden.industrialkioskbrowser.config.ConfigStore
import de.ictbaden.industrialkioskbrowser.config.Profile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import java.io.File

/** A file field that does nothing says why. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class FileUploadTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private lateinit var activity: BrowserActivity

    @Before
    fun setUp() {
        ConfigStore.reset()
        File(context.filesDir, "config.json").delete()
    }

    @Test
    fun `with file upload off a message appears instead of the chooser`() {
        assertFalse(choose(allowed = false))
        assertEquals(
            context.getString(R.string.message_with_code, context.getString(R.string.file_upload_disabled), "IKB-0015"),
            ShadowToast.getTextOfLatestToast(),
        )
        assertNull(shadowOf(activity).nextStartedActivityForResult)
    }

    @Test
    fun `without an app to choose files the message says so`() {
        shadowOf(context as Application).checkActivities(true)
        assertFalse(choose(allowed = true))
        assertEquals(
            context.getString(R.string.message_with_code, context.getString(R.string.file_chooser_missing), "IKB-0016"),
            ShadowToast.getTextOfLatestToast(),
        )
    }

    @Test
    fun `an allowed upload opens the chooser without a message`() {
        assertTrue(choose(allowed = true))
        assertEquals(Intent.ACTION_GET_CONTENT, shadowOf(activity).nextStartedActivityForResult.intent.action)
        assertNull(ShadowToast.getLatestToast())
    }

    private fun choose(allowed: Boolean): Boolean {
        val profile = Profile(id = "up", name = "Upload", startUrl = "https://wms.example.com/", allowFileUpload = allowed)
        ConfigStore.get(context).update { it.upsert(profile) }
        val intent = Intent(context, BrowserActivity::class.java).putExtra(BrowserActivity.EXTRA_PROFILE_ID, profile.id)
        activity = Robolectric.buildActivity(BrowserActivity::class.java, intent).setup().get()
        val webView = activity.findViewById<ViewGroup>(R.id.webContainer).getChildAt(0) as WebView
        return shadowOf(webView).webChromeClient.onShowFileChooser(webView, ValueCallback<Array<Uri>> { }, params)
    }

    private val params = object : WebChromeClient.FileChooserParams() {
        override fun getMode() = MODE_OPEN
        override fun getAcceptTypes() = arrayOf("image/*")
        override fun isCaptureEnabled() = false
        override fun getTitle() = null
        override fun getFilenameHint() = null
        override fun createIntent() = Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
    }
}
