package de.ictbaden.industrialkioskbrowser.ui

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.RestrictionsManager
import android.os.Bundle
import android.os.Looper
import android.view.View
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ictbaden.industrialkioskbrowser.R
import de.ictbaden.industrialkioskbrowser.config.ConfigStore
import de.ictbaden.industrialkioskbrowser.config.Profile
import de.ictbaden.industrialkioskbrowser.provisioning.ConfigReceiver
import de.ictbaden.industrialkioskbrowser.provisioning.Provisioning
import de.ictbaden.industrialkioskbrowser.web.BrowserActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

/** When the startup profile opens by itself: also when the configuration arrives after the first start of the app. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class MainActivityTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        ConfigStore.reset()
        listOf("config.json", "config.json.bak", "config.json.broken").forEach { File(context.filesDir, it).delete() }
        context.getSharedPreferences("provisioning", Context.MODE_PRIVATE).edit().clear().commit()
        Provisioning.appFolderFile(context)!!.delete()
        Provisioning.takeArrived()
        MainActivity.autoLaunched = false
        // Broadcasts without admin password are accepted on managed devices only.
        val owner = ComponentName("com.example.mdm", "com.example.mdm.Admin")
        shadowOf(context.getSystemService(DevicePolicyManager::class.java)).apply {
            setActiveAdmin(owner)
            setDeviceOwner(owner)
        }
    }

    @Test
    fun `the startup profile opens with the app, once per process`() {
        ConfigStore.get(context).update { it.upsert(kiosk) }
        val main = start()
        assertEquals("kiosk", opened(main))
        assertNull(opened(main))
        main.pause().resume()
        idle()
        assertNull(opened(main))
        assertNull(opened(start()))
    }

    @Test
    fun `a managed configuration that arrives later opens its startup profile`() {
        val main = start()
        assertNull(opened(main))
        restrict(json)
        context.sendBroadcast(Intent(Intent.ACTION_APPLICATION_RESTRICTIONS_CHANGED))
        idle()
        assertEquals("kiosk", opened(main))
        assertNull(opened(main))
    }

    @Test
    fun `so does one that arrives while another app is in front`() {
        val main = start().pause()
        restrict(json)
        main.resume()
        idle()
        assertEquals("kiosk", opened(main))
    }

    @Test
    fun `so does a broadcast, in front or not`() {
        val main = start()
        broadcast(json)
        idle()
        assertEquals("kiosk", opened(main))

        setUp()
        val paused = start().pause()
        broadcast(json)
        idle()
        assertNull(opened(paused))
        paused.resume()
        idle()
        assertEquals("kiosk", opened(paused))
    }

    @Test
    fun `so does a configuration file, within a few seconds`() {
        val main = start()
        Provisioning.appFolderFile(context)!!.writeText(json)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(6))
        assertEquals("kiosk", opened(main))
    }

    @Test
    fun `a startup profile chosen in the settings waits for the next start`() {
        val main = start().pause()
        ConfigStore.get(context).update { it.upsert(kiosk) } // the settings are a screen of their own
        main.resume()
        idle()
        assertNull(opened(main))
        assertEquals("kiosk", opened(start()))
    }

    @Test
    fun `a new configuration does not pull anybody away from the list twice`() {
        ConfigStore.get(context).update { it.upsert(kiosk) }
        val main = start()
        assertEquals("kiosk", opened(main))
        broadcast("""{"profiles":[{"id":"other","startUrl":"https://wms.example.com/2","launchOnStartup":true}]}""")
        idle()
        assertNull(opened(main))
    }

    @Test
    fun `after Exit the next start counts as a new one`() {
        ConfigStore.get(context).update { it.upsert(kiosk) }
        assertEquals("kiosk", opened(start()))
        val intent = Intent(context, BrowserActivity::class.java).putExtra(BrowserActivity.EXTRA_PROFILE_ID, "kiosk")
        val browser = Robolectric.buildActivity(BrowserActivity::class.java, intent).setup().get()
        browser.showMenu()
        val exit = ArrayList<View>()
        ShadowDialog.getLatestDialog().window!!.decorView.findViewsWithText(exit, context.getString(R.string.action_exit), View.FIND_VIEWS_WITH_TEXT)
        (exit.single().parent as View).performClick()
        idle()
        assertTrue(browser.isFinishing)
        assertEquals("kiosk", opened(start()))
    }

    @Test
    fun `with a damaged configuration and a full storage the app still starts`() {
        val file = File(context.filesDir, "config.json")
        // Neither a new config.json nor a second copy can be written.
        val blocked = listOf("config.json.tmp", "config.json.bak.tmp").map { File(context.filesDir, it) }
        for (recovery in ConfigStore.Recovery.entries) {
            blocked.forEach(File::delete)
            setUp()
            ConfigStore.get(context).update { it.upsert(kiosk) }
            file.writeText("") // what a power cut leaves behind
            if (recovery == ConfigStore.Recovery.DEFAULTS) File(context.filesDir, "config.json.bak").delete()
            assertTrue(blocked.all(File::mkdir))

            // Every start is the same until there is space again.
            repeat(2) {
                ConfigStore.reset()
                MainActivity.autoLaunched = false
                val main = start()
                assertEquals(recovery, ConfigStore.get(context).recovered)
                assertEquals(if (recovery == ConfigStore.Recovery.BACKUP) "kiosk" else null, opened(main))
                main.pause().resume()
                val error = Provisioning.lastError(context)!!
                assertEquals(error, 1, error.lines().size)
                assertTrue(error, error.contains("Stored configuration was unreadable"))
            }
            blocked.forEach(File::delete)
            start()
            assertNull(ConfigStore.get(context).recovered)
            ConfigStore.reset()
            assertNull(ConfigStore.get(context).recovered)
            assertEquals(recovery == ConfigStore.Recovery.BACKUP, ConfigStore.get(context).config.profile("kiosk")?.id == "kiosk")
        }
    }

    private val kiosk = Profile(id = "kiosk", name = "Kiosk", startUrl = "https://wms.example.com/", launchOnStartup = true)
    private val json = """{"profiles":[{"id":"kiosk","startUrl":"https://wms.example.com/","launchOnStartup":true}]}"""

    private fun start(): ActivityController<MainActivity> = Robolectric.buildActivity(MainActivity::class.java).setup().also { idle() }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** The profile that was opened, `null` when none was. */
    private fun opened(main: ActivityController<MainActivity>): String? {
        val intent = shadowOf(main.get()).nextStartedActivity ?: return null
        assertEquals(BrowserActivity::class.java.name, intent.component?.className)
        return intent.getStringExtra(BrowserActivity.EXTRA_PROFILE_ID)
    }

    private fun restrict(json: String) =
        shadowOf(context.getSystemService(RestrictionsManager::class.java)).setApplicationRestrictions(Bundle().apply { putString("config_json", json) })

    private fun broadcast(json: String) =
        ConfigReceiver().onReceive(context, Intent(context.packageName + ConfigReceiver.ACTION_SUFFIX).putExtra(ConfigReceiver.EXTRA_CONFIG, json))
}
