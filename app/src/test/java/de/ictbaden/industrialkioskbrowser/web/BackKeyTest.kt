package de.ictbaden.industrialkioskbrowser.web

import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ictbaden.industrialkioskbrowser.config.ConfigStore
import de.ictbaden.industrialkioskbrowser.config.KeyboardSettings
import de.ictbaden.industrialkioskbrowser.config.KioskSettings
import de.ictbaden.industrialkioskbrowser.config.Profile
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.time.Duration

/** In a kiosk without toolbar the back key is the only way to the menu, and nothing may take it away. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class BackKeyTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        ConfigStore.reset()
        File(context.filesDir, "config.json").delete()
        ShadowDialog.reset()
        val profile = Profile(
            id = "kiosk", name = "Kiosk", startUrl = "https://wms.example.com/app",
            keyboard = KeyboardSettings(backKey = "{F1}"), kiosk = KioskSettings(hideToolbar = true),
        )
        ConfigStore.get(context).update { it.upsert(profile) }
    }

    @Test
    fun `five times back opens the menu although the key is remapped`() {
        val activity = open()
        repeat(4) { back(activity, afterMs = 300) }
        assertNull(ShadowDialog.getLatestDialog())
        back(activity, afterMs = 300)
        assertNotNull(ShadowDialog.getLatestDialog())
    }

    @Test
    fun `ordinary use of the key does not open it`() {
        val activity = open()
        repeat(12) { back(activity, afterMs = 1_000) }
        assertNull(ShadowDialog.getLatestDialog())
    }

    private fun open(): BrowserActivity {
        val intent = Intent(context, BrowserActivity::class.java).putExtra(BrowserActivity.EXTRA_PROFILE_ID, "kiosk")
        return Robolectric.buildActivity(BrowserActivity::class.java, intent).setup().get()
    }

    private fun back(activity: BrowserActivity, afterMs: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(afterMs))
        activity.onBackPressedDispatcher.onBackPressed()
    }
}
