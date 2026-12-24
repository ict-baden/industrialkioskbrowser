package de.ictbaden.industrialkioskbrowser.provisioning

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.RestrictionsManager
import android.os.Bundle
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ictbaden.industrialkioskbrowser.config.AppConfig
import de.ictbaden.industrialkioskbrowser.config.ConfigStore
import de.ictbaden.industrialkioskbrowser.config.GlobalSettings
import de.ictbaden.industrialkioskbrowser.config.PasswordHasher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ConfigReceiverTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val store get() = ConfigStore.get(context)

    @Before
    fun setUp() {
        ConfigStore.reset()
        File(context.filesDir, "config.json").delete()
    }

    @Test
    fun `refuses a foreign configuration on an unmanaged device without password`() {
        send()
        assertNotEquals(EVIL_URL, store.config.profiles.first().startUrl)
        assertEquals(true, Provisioning.lastError(context)?.contains("not managed"))
    }

    @Test
    fun `accepts the broadcast on a device with a device owner`() {
        val owner = ComponentName("com.example.mdm", "com.example.mdm.Admin")
        val dpm = shadowOf(context.getSystemService(DevicePolicyManager::class.java))
        dpm.setActiveAdmin(owner)
        dpm.setDeviceOwner(owner)
        send()
        assertEquals(EVIL_URL, store.config.profiles.single().startUrl)
    }

    @Test
    fun `accepts the broadcast with the admin password only`() {
        store.import(AppConfig.initial("Demo").copy(global = GlobalSettings(adminPasswordHash = PasswordHasher.hash("secret"))))
        send()
        send(password = "wrong")
        assertNotEquals(EVIL_URL, store.config.profiles.first().startUrl)
        send(password = "secret")
        assertEquals(EVIL_URL, store.config.profiles.single().startUrl)
    }

    @Test
    fun `the result names what was not understood`() {
        store.import(AppConfig.initial("Demo").copy(global = GlobalSettings(adminPasswordHash = PasswordHasher.hash("secret"))))
        val intent = Intent(context.packageName + ConfigReceiver.ACTION_SUFFIX)
            .putExtra(ConfigReceiver.EXTRA_CONFIG, """{"profiles":[{"startUrl":"https://wms.example.com","allowlist":["wms.example.com"]}]}""")
            .putExtra(ConfigReceiver.EXTRA_ADMIN_PASSWORD, "secret")
            .setPackage(context.packageName)
        var result: String? = null
        val collect = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                result = resultData
            }
        }
        context.sendOrderedBroadcast(intent, null, collect, null, Activity.RESULT_CANCELED, null, null)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(true, result?.startsWith("1 profile(s) installed; warnings: profiles[0].allowlist: "))
        assertEquals(true, Provisioning.lastWarnings(context)?.startsWith("INSTALL_CONFIG:\nprofiles[0].allowlist: "))
    }

    @Test
    fun `after the loss of the configuration the managed password is back before a broadcast is checked`() {
        val restrictions = Bundle().apply {
            putString("config_json", """{"profiles":[{"startUrl":"https://wms.example.com"}]}""")
            putString("admin_password", "secret")
        }
        shadowOf(context.getSystemService(RestrictionsManager::class.java)).setApplicationRestrictions(restrictions)
        Provisioning.applyAll(context)
        listOf("config.json", "config.json.bak").forEach { File(context.filesDir, it).writeText("") }
        ConfigStore.reset()

        send() // the first thing the new process gets to see, without password
        assertEquals("https://wms.example.com", store.config.profiles.single().startUrl)
        assertEquals(true, PasswordHasher.verify("secret", store.config.global.adminPasswordHash))
    }

    private fun send(password: String? = null) {
        val intent = Intent(context.packageName + ConfigReceiver.ACTION_SUFFIX)
            .putExtra(ConfigReceiver.EXTRA_CONFIG, """{"profiles":[{"startUrl":"$EVIL_URL"}]}""")
        password?.let { intent.putExtra(ConfigReceiver.EXTRA_ADMIN_PASSWORD, it) }
        ConfigReceiver().onReceive(context, intent)
    }

    private companion object {
        const val EVIL_URL = "https://phishing.example"
    }
}
