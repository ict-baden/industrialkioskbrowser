package de.ictbaden.industrialkioskbrowser.config

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/** What a new process finds when `config.json` was damaged, or comes from an older version of the app. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ConfigStoreTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val file get() = File(context.filesDir, "config.json")
    private val backup get() = File(context.filesDir, "config.json.bak")
    private val broken get() = File(context.filesDir, "config.json.broken")

    @Before
    fun setUp() {
        listOf(file, backup, broken).forEach(File::delete)
        ConfigStore.reset()
    }

    /** The app starts again. */
    private fun restarted(): ConfigStore {
        ConfigStore.reset()
        return ConfigStore.get(context)
    }

    private fun save() = ConfigStore.get(context).update {
        AppConfig(
            global = GlobalSettings(adminPasswordHash = PasswordHasher.hash("secret"), hideExit = true),
            profiles = listOf(Profile("wms", "WMS", "https://wms.example.com")),
        )
    }

    @Test
    fun `an empty config file is replaced by the backup`() {
        val saved = save()
        file.writeText("") // what a power cut leaves behind

        val store = restarted()
        assertEquals(saved, store.config)
        assertEquals(ConfigStore.Recovery.BACKUP, store.recovered)
        assertTrue(broken.exists())
        // Repaired: the next start reads config.json again.
        assertNull(restarted().recovered)
        assertEquals(saved, ConfigStore.get(context).config)
    }

    @Test
    fun `a missing config file is replaced by the backup`() {
        val saved = save()
        assertTrue(file.delete())
        assertEquals(saved, restarted().config)
    }

    @Test
    fun `a configuration of 1_0_1 gets its backup with the first start, not with the first change`() {
        save()
        val text = file.readText()
        assertTrue(backup.delete()) // 1.0.1 only had config.json
        val saved = restarted().config
        assertEquals(text, backup.readText())
        assertEquals("the file itself is left alone", text, file.readText())

        file.writeText("")
        val store = restarted()
        assertEquals(ConfigStore.Recovery.BACKUP, store.recovered)
        assertEquals(saved, store.config)
        assertTrue(store.config.global.hideExit)
    }

    @Test
    fun `a full storage does not keep the app from starting without a backup`() {
        val saved = save()
        assertTrue(backup.delete())
        val blocked = File(context.filesDir, "config.json.bak.tmp").apply { mkdir() }
        try {
            assertEquals(saved, restarted().config)
            assertFalse(backup.exists())
        } finally {
            blocked.delete()
        }
    }

    @Test
    fun `without a readable file the loss is remembered until it is dealt with`() {
        save()
        file.writeText("{")
        backup.writeText("{")
        assertEquals(ConfigStore.Recovery.DEFAULTS, restarted().recovered)
        // The process may end before anybody could react.
        assertEquals(ConfigStore.Recovery.DEFAULTS, restarted().recovered)
        ConfigStore.get(context).recoveryHandled()
        assertNull(restarted().recovered)
        assertEquals(AppConfig.DEMO_PROFILE_ID, ConfigStore.get(context).config.profiles.single().id)
    }

    @Test
    fun `a new installation is no loss`() {
        assertNull(restarted().recovered)
        assertEquals(AppConfig.DEMO_PROFILE_ID, ConfigStore.get(context).config.profiles.single().id)
    }

    @Test
    fun `a change that could not be read again is not saved`() {
        val saved = save()
        try {
            // "fixed" without a width: the reader requires it.
            ConfigStore.get(context).update { config ->
                config.copy(profiles = config.profiles.map { it.copy(viewport = ViewportSettings(mode = ViewportMode.FIXED)) })
            }
            fail("saved")
        } catch (e: ConfigException) {
            assertTrue(e.message!!, e.message!!.contains("viewport.width"))
        }
        assertEquals(saved, ConfigStore.get(context).config)
        assertEquals(saved, restarted().config)
    }

    @Test
    fun `a file stored by an older version still loads although an import of it would be refused`() {
        val profile = """"id":"wms","name":"WMS","startUrl":"https://wms.example.com""""
        val hash = PasswordHasher.hash("secret")
        for (old in listOf(
            // Accepted up to 1.0.1.
            """"scanner":{"data":{"replace":[{"find":"^0+","with":"${'$'}2","regex":true}]}}""",
            """"injections":[{"match":{"url":"\\Q/pick/\\E","type":"regex"},"css":"a{}"}]""",
            // Stored by the settings of 1.0.1, which then fell back to the demo profile at the next start.
            """"scanner":{"ocr":{"mode":"pattern","pattern":null}}""",
            """"sounds":{"scanOk":"res:beep.wav"}""",
        )) {
            val text = """{"version":2,"global":{"adminPasswordHash":"$hash","hideExit":true},"profiles":[{$profile,$old}]}"""
            try {
                ConfigJson.parse(text)
                fail("import accepted $old")
            } catch (_: ConfigException) {
            }
            file.writeText(text)
            val store = restarted()
            assertNull(old, store.recovered)
            assertEquals(old, "wms", store.config.profiles.single().id)
            assertEquals(hash, store.config.global.adminPasswordHash)
            // It can also be changed: saving checks the same way.
            store.update { it.copy(global = it.global.copy(hideExit = false)) }
            assertFalse(restarted().config.global.hideExit)
        }
    }
}
