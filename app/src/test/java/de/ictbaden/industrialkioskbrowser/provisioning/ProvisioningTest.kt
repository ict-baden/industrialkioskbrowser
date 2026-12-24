package de.ictbaden.industrialkioskbrowser.provisioning

import android.content.Context
import android.content.RestrictionsManager
import android.os.Build
import android.os.Bundle
import android.os.UserManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ictbaden.industrialkioskbrowser.config.AppConfig
import de.ictbaden.industrialkioskbrowser.config.ConfigJson
import de.ictbaden.industrialkioskbrowser.config.ConfigStore
import de.ictbaden.industrialkioskbrowser.config.GlobalSettings
import de.ictbaden.industrialkioskbrowser.config.PasswordHasher
import de.ictbaden.industrialkioskbrowser.web.UrlPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ProvisioningTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val store get() = ConfigStore.get(context)
    private val file get() = Provisioning.appFolderFile(context)!!
    private val enterpriseFile get() = File(context.cacheDir, "enterprise-usr/${Provisioning.CONFIG_FILE_NAME}")

    @Before
    fun setUp() {
        ConfigStore.reset()
        File(context.filesDir, "config.json").delete()
        context.getSharedPreferences("provisioning", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("admin_gate", Context.MODE_PRIVATE).edit().clear().commit()
        file.delete()
        enterpriseFile.delete()
        Provisioning.enterpriseFile = enterpriseFile
    }

    @Test
    fun `enterprise folder file sets the first admin password and is checked from then on`() {
        // First provisioning (StageNow): nothing is protected yet, the file is accepted and sets the password.
        write("""{"global":{"adminPassword":"first"},"profiles":[{"startUrl":"$URL"}]}""", enterpriseFile)
        Provisioning.applyAll(context)
        assertEquals(URL, store.config.profiles.single().startUrl)
        val hash = store.config.global.adminPasswordHash
        assertTrue(PasswordHasher.verify("first", hash!!))
        assertEquals("file with plain password is deleted", false, enterpriseFile.exists())

        // /enterprise/usr is world-writable on Zebra devices: another app drops its own configuration and password.
        write("""{"global":{"adminPassword":"attacker"},"profiles":[{"startUrl":"https://evil.example"}]}""", enterpriseFile)
        Provisioning.applyAll(context)
        assertEquals(URL, store.config.profiles.single().startUrl)
        assertEquals(hash, store.config.global.adminPasswordHash)
        assertTrue(Provisioning.lastError(context)!!.contains("admin_password"))

        // The same without any password, and with a hash of its own.
        val foreignHash = PasswordHasher.hash("attacker")
        write("""{"global":{"adminPasswordHash":"$foreignHash"},"profiles":[{"startUrl":"https://evil.example"}]}""", enterpriseFile)
        Provisioning.applyAll(context)
        assertEquals(URL, store.config.profiles.single().startUrl)
        assertEquals(hash, store.config.global.adminPasswordHash)

        // The administrator's file names the current password: applied, the password stays.
        write("""{"global":{"adminPassword":"first"},"profiles":[{"startUrl":"$URL/new"}]}""", enterpriseFile)
        Provisioning.applyAll(context)
        assertEquals("$URL/new", store.config.profiles.single().startUrl)
        assertEquals(hash, store.config.global.adminPasswordHash)
        assertNull(Provisioning.lastError(context))
    }

    @Test
    fun `enterprise folder file with only a hash stays on the device`() {
        // For a file that should survive an enterprise reset: no plain password in it, so nothing to delete.
        val hash = PasswordHasher.hash("first")
        write("""{"global":{"adminPasswordHash":"$hash"},"profiles":[{"startUrl":"$URL"}]}""", enterpriseFile)
        Provisioning.applyAll(context)
        assertEquals(URL, store.config.profiles.single().startUrl)
        assertEquals(hash, store.config.global.adminPasswordHash)
        assertTrue(enterpriseFile.exists())
    }

    @Test
    fun `app folder file is applied without password from Android 11 on`() {
        write("""{"profiles":[{"startUrl":"$URL"}]}""")
        Provisioning.applyAll(context)
        assertEquals(URL, store.config.profiles.single().startUrl)
    }

    @Test
    fun `app folder file is refused before Android 11 on an unmanaged device without password`() {
        val refusal = Provisioning.appFolderRefusal(context, "{}", sdk = Build.VERSION_CODES.Q)
        assertNotNull(refusal)
        assertTrue(refusal!!.contains("Android 11"))
    }

    @Test
    fun `app folder file needs the current admin password and keeps it`() {
        val hash = PasswordHasher.hash("secret")
        store.import(AppConfig.initial("Demo").copy(global = GlobalSettings(adminPasswordHash = hash)))

        write("""{"global":{"adminPassword":"other"},"profiles":[{"startUrl":"$URL"}]}""")
        Provisioning.applyAll(context)
        assertNotEquals(URL, store.config.profiles.first().startUrl)
        assertTrue(Provisioning.lastError(context)!!.contains("admin_password"))

        write("""{"global":{"adminPassword":"secret"},"profiles":[{"startUrl":"$URL", "name":"changed"}]}""")
        Provisioning.applyAll(context)
        assertEquals(URL, store.config.profiles.single().startUrl)
        assertEquals(hash, store.config.global.adminPasswordHash)
        assertNull(Provisioning.lastError(context))
        assertEquals("file with plain password is deleted", false, file.exists())
    }

    @Test
    fun `wrong passwords lock the gate`() {
        val hash = PasswordHasher.hash("secret")
        val broadcast = AdminGate.Source.BROADCAST
        repeat(AdminGate.MAX_FAILURES) {
            assertEquals(AdminGate.Result.WRONG, AdminGate.check(context, broadcast, "wrong", hash, now = 1_000))
        }
        assertEquals(AdminGate.Result.LOCKED, AdminGate.check(context, broadcast, "secret", hash, now = 2_000))
        // Broadcast spam does not block the configuration file.
        assertEquals(AdminGate.Result.OK, AdminGate.check(context, AdminGate.Source.FILE, "secret", hash, now = 2_000))
        assertEquals(AdminGate.Result.OK, AdminGate.check(context, broadcast, "secret", hash, now = 2_000 + AdminGate.LOCKOUT_MS))
    }

    @Test
    fun `a lock from a clock that was far ahead is ignored`() {
        val hash = PasswordHasher.hash("secret")
        repeat(AdminGate.MAX_FAILURES) { AdminGate.check(context, AdminGate.Source.FILE, "wrong", hash, now = 10 * AdminGate.LOCKOUT_MS) }
        assertTrue(AdminGate.isLocked(context, AdminGate.Source.FILE, now = 10 * AdminGate.LOCKOUT_MS))
        assertEquals(false, AdminGate.isLocked(context, AdminGate.Source.FILE, now = 1_000))
    }

    @Test
    fun `password hashes with absurd iteration counts are rejected`() {
        val hash = PasswordHasher.hash("secret")
        assertTrue(PasswordHasher.verify("secret", hash))
        val huge = hash.replaceFirst("\$60000\$", "\$2000000000\$")
        assertEquals(false, PasswordHasher.isHash(huge))
        assertEquals(false, PasswordHasher.verify("secret", huge))
    }

    @Test
    fun `an invalid file does not leak its text into the provisioning error`() {
        // Android's org.json puts the whole input into the exception message, including a plain admin password.
        write("""{"global":{"adminPassword":"S3cretPW"}, broken""")
        Provisioning.applyAll(context)
        val error = Provisioning.lastError(context)!!
        assertTrue(error, error.contains("Invalid JSON"))
        assertEquals(false, error.contains("S3cretPW"))
    }

    @Test
    fun `a file that is valid JSON but no object does not leak its text either`() {
        // org.json then reports "Value <the whole value> of type … cannot be converted to JSONObject".
        for (text in listOf(
            """[{"global":{"adminPassword":"S3cretPW"},"profiles":[]}]""", // wrapped in an array
            """"{\"global\":{\"adminPassword\":\"S3cretPW\"}}"""", // escaped once too often: a JSON string
            """adminPassword=S3cretPW""", // not JSON at all
        )) {
            write(text)
            Provisioning.applyAll(context)
            val error = Provisioning.lastError(context)!!
            assertTrue(error, error.contains("Invalid JSON"))
            assertEquals(error, false, error.contains("S3cretPW"))
        }
    }

    @Test
    fun `a deeply nested or huge file is refused instead of crashing`() {
        write("[".repeat(50_000))
        Provisioning.applyAll(context)
        assertTrue(Provisioning.lastError(context)!!.contains("Invalid JSON"))
        assertEquals(AppConfig.DEMO_PROFILE_ID, store.config.profiles.single().id)

        write(" ".repeat(ConfigJson.MAX_LENGTH + 1))
        Provisioning.applyAll(context)
        assertTrue(Provisioning.lastError(context)!!.contains("larger than"))
    }

    @Test
    fun `a file too large to read is refused before it is read`() {
        // 3 GB, sparse: reading it throws OutOfMemoryError (an Error, not caught as a rejected configuration),
        // and because the fingerprint is stored after the import the app would crash again on every start.
        file.parentFile!!.mkdirs()
        java.io.RandomAccessFile(file, "rw").use { it.setLength(3L * 1024 * 1024 * 1024) }
        try {
            Provisioning.applyAll(context)
            assertTrue(Provisioning.lastError(context)!!.contains("larger than"))
            assertEquals(AppConfig.DEMO_PROFILE_ID, store.config.profiles.single().id)
            // Refused once, not on every check: the fingerprint is stored.
            context.getSharedPreferences("provisioning", Context.MODE_PRIVATE).edit().remove("last_error").commit()
            Provisioning.applyAll(context)
            assertNull(Provisioning.lastError(context))
        } finally {
            file.delete()
        }
    }

    @Test
    fun `a refused file with a plain password is deleted`() {
        val hash = PasswordHasher.hash("secret")
        store.import(AppConfig.initial("Demo").copy(global = GlobalSettings(adminPasswordHash = hash)))
        for (json in listOf(
            """{"global":{"adminPassword":"secret","trustedCertificates":["broken"]},"profiles":[{"startUrl":"$URL"}]}""", // invalid
            """{"global":{"adminPassword":"wrong"},"profiles":[{"startUrl":"$URL"}]}""", // refused
            """{"global":{"adminPassword":"secret"},""", // no JSON
            """{"global":{"exitPassword":"secret"},"profiles":[{"startUrl":"$URL"}]}""",
        )) {
            write(json)
            Provisioning.applyAll(context)
            assertFalse(json, file.exists())
            val error = Provisioning.lastError(context)!!
            assertTrue(error, error.endsWith("the file was deleted, it contained a plain password"))
            assertFalse(error, error.contains("secret"))
            assertEquals(hash, store.config.global.adminPasswordHash)
            assertNotEquals(URL, store.config.profiles.first().startUrl)
        }
        // Without a password in it there is nothing to protect.
        write("""{"global":{"adminPasswordHash":"$hash","trustedCertificates":["broken"]},"profiles":[]}""")
        Provisioning.applyAll(context)
        assertTrue(file.exists())
        assertFalse(Provisioning.lastError(context)!!.contains("file was deleted"))
    }

    @Test
    fun `the same file is checked again after it was refused and deleted`() {
        store.import(AppConfig.initial("Demo").copy(global = GlobalSettings(adminPasswordHash = PasswordHasher.hash("old"))))
        val json = """{"global":{"adminPassword":"new"},"profiles":[{"startUrl":"$URL"}]}"""
        write(json)
        val modified = file.lastModified()
        Provisioning.applyAll(context)
        assertFalse(file.exists())

        // The password is changed on the device, the tool sends the unchanged file.
        store.update { it.copy(global = it.global.copy(adminPasswordHash = PasswordHasher.hash("new"))) }
        write(json)
        file.setLastModified(modified)
        Provisioning.applyAll(context)
        assertEquals(URL, store.config.profiles.single().startUrl)
    }

    @Test
    fun `a file that is still being written is not deleted`() {
        val json = """{"global":{"adminPassword":"secret"},"profiles":[{"startUrl":"$URL"}]}"""
        write(json.take(60))
        file.setLastModified(System.currentTimeMillis() - 1_000)
        Provisioning.applyAll(context)
        assertTrue(file.exists())
        assertTrue(Provisioning.lastError(context)!!.contains("Invalid JSON"))
        // The rest arrives.
        write(json)
        Provisioning.applyAll(context)
        assertEquals(URL, store.config.profiles.single().startUrl)
        assertNull(Provisioning.lastError(context))

        // Nothing more came for a while.
        write(json.take(60))
        file.setLastModified(System.currentTimeMillis() - 60_000)
        Provisioning.applyAll(context)
        assertFalse(file.exists())
    }

    @Test
    fun `the file for the enterprise reset stays, a plain exit password in it is pointed out`() {
        val hash = PasswordHasher.hash("first")
        write("""{"global":{"adminPasswordHash":"$hash","exitPassword":"exit"},"profiles":[{"startUrl":"$URL"}]}""", enterpriseFile)
        Provisioning.applyAll(context)
        assertEquals(URL, store.config.profiles.single().startUrl)
        assertTrue(enterpriseFile.exists())
        assertTrue(Provisioning.lastWarnings(context)!!.contains("global.exitPassword"))
    }

    @Test
    fun `after the loss of the configuration the managed configuration is applied again`() {
        manage("""{"global":{"adminPassword":"secret","hideExit":true},"profiles":[{"id":"wms","startUrl":"$URL"}]}""")
        Provisioning.applyAll(context)
        assertNull(Provisioning.lastError(context))
        listOf("config.json", "config.json.bak").forEach { File(context.filesDir, it).writeText("") }
        ConfigStore.reset()

        Provisioning.applyAll(context)
        assertEquals("wms", store.config.profiles.single().id)
        assertTrue(PasswordHasher.verify("secret", store.config.global.adminPasswordHash))
        assertTrue(store.config.global.hideExit)
        assertTrue(Provisioning.lastError(context)!!.contains("Stored configuration was unreadable"))
        // Only once: a change on the device is not lost with the next start.
        store.update { it.copy(global = it.global.copy(hideExit = false)) }
        ConfigStore.reset()
        Provisioning.applyAll(context)
        assertFalse(store.config.global.hideExit)
    }

    @Test
    fun `a newer version applies what an older one did not understand`() {
        manage("""{"profiles":[{"id":"wms","startUrl":"$URL","futureField":1}]}""")
        Provisioning.applyAll(context, versionCode = 1)
        assertTrue(Provisioning.lastWarnings(context)!!.contains("profiles[0].futureField"))
        rename("changed on the device")

        Provisioning.applyAll(context, versionCode = 1)
        assertEquals("changed on the device", store.config.profiles.single().name)
        Provisioning.applyAll(context, versionCode = 2)
        assertEquals(URL, store.config.profiles.single().name)
        // Applied by version 2, not with every start.
        rename("changed again")
        Provisioning.applyAll(context, versionCode = 2)
        assertEquals("changed again", store.config.profiles.single().name)
    }

    @Test
    fun `a configuration that was understood is not applied again after an update`() {
        manage("""{"profiles":[{"id":"wms","startUrl":"$URL"}]}""")
        Provisioning.applyAll(context, versionCode = 1)
        assertNull(Provisioning.lastWarnings(context))
        rename("changed on the device")
        Provisioning.applyAll(context, versionCode = 2)
        assertEquals("changed on the device", store.config.profiles.single().name)
    }

    @Test
    fun `a refused configuration is tried again by a newer version`() {
        manage("""{"version":99,"profiles":[{"startUrl":"$URL"}]}""")
        Provisioning.applyAll(context, versionCode = 1)
        context.getSharedPreferences("provisioning", Context.MODE_PRIVATE).edit().remove("last_error").commit()
        Provisioning.applyAll(context, versionCode = 1)
        assertNull(Provisioning.lastError(context))
        Provisioning.applyAll(context, versionCode = 2)
        assertTrue(Provisioning.lastError(context)!!.contains("version 99"))
    }

    @Test
    fun `a refused allow_list is tried again by a newer version`() {
        manageSimple { putString("allow_list", "wms.example.com:80a") }
        Provisioning.applyAll(context, versionCode = 1)
        context.getSharedPreferences("provisioning", Context.MODE_PRIVATE).edit().remove("last_error").commit()
        Provisioning.applyAll(context, versionCode = 1)
        assertNull(Provisioning.lastError(context))
        Provisioning.applyAll(context, versionCode = 2)
        assertTrue(Provisioning.lastError(context)!!.contains("allow_list"))
    }

    @Test
    fun `a file that stayed on the device is not refused after an update`() {
        // Contains only the hash, so it could not prove anything now that the password is set.
        write("""{"global":{"adminPasswordHash":"${PasswordHasher.hash("first")}"},"profiles":[{"startUrl":"$URL","futureField":1}]}""", enterpriseFile)
        Provisioning.applyAll(context, versionCode = 1)
        assertEquals(URL, store.config.profiles.single().startUrl)
        repeat(AdminGate.MAX_FAILURES) { Provisioning.applyAll(context, versionCode = 2 + it) }
        assertNull(Provisioning.lastError(context))
        assertFalse(AdminGate.isLocked(context, AdminGate.Source.FILE))
    }

    @Test
    fun `the simple mode limits the managed profile to allow_list`() {
        manageSimple { putString("allow_list", " wms.example.com, sso.example.com:8443\nhttps://help.example.org\r\n,") }
        Provisioning.applyAll(context)
        assertNull(Provisioning.lastError(context))
        val profile = store.config.profile(Provisioning.MANAGED_PROFILE_ID)!!
        assertEquals(listOf("wms.example.com", "sso.example.com:8443", "https://help.example.org"), profile.allowList)
        assertTrue(UrlPolicy.isAllowed("https://sso.example.com:8443/login", profile))
        assertFalse(UrlPolicy.isAllowed("https://evil.example/", profile))
        assertTrue(store.config.global.hideExit)
    }

    @Test
    fun `the simple mode without allow_list stays as it was`() {
        for (empty in listOf(null, "", "  ")) {
            manageSimple { empty?.let { putString("allow_list", it) } }
            Provisioning.applyAll(context)
            assertNull(Provisioning.lastError(context))
            assertEquals(emptyList<String>(), store.config.profile(Provisioning.MANAGED_PROFILE_ID)!!.allowList)
        }
    }

    @Test
    fun `an allow_list that cannot be read never opens the browser for every host`() {
        manageSimple { putString("allow_list", "wms.example.com") }
        Provisioning.applyAll(context)
        for (broken in listOf("wms.example.com, sso.example.com:80a", "wms.example.com; sso.example.com", "ftp://wms.example.com", ", ,", arrayOf("wms.example.com"))) {
            manageSimple { if (broken is String) putString("allow_list", broken) else putStringArray("allow_list", arrayOf("wms.example.com")) }
            Provisioning.applyAll(context)
            val error = Provisioning.lastError(context)
            assertTrue("$broken: $error", error.orEmpty().contains("allow_list"))
            assertEquals(listOf("wms.example.com"), store.config.profile(Provisioning.MANAGED_PROFILE_ID)!!.allowList)
        }
        manageSimple { putString("allow_list", "wms.example.com, sso.example.com:80a") }
        Provisioning.applyAll(context)
        assertTrue(Provisioning.lastError(context)!!.endsWith("allow_list: cannot read \"sso.example.com:80a\""))
    }

    @Test
    fun `config_json keeps its priority over allow_list, its notes go with it`() {
        manageSimple {
            putString("allow_list", "wms.example.com")
            putString("config_json", """{"profiles":[{"id":"wms","startUrl":"$URL","futureField":1}]}""")
        }
        Provisioning.applyAll(context)
        assertEquals("wms", store.config.profiles.single().id)
        assertEquals(emptyList<String>(), store.config.profiles.single().allowList)
        assertNotNull(Provisioning.lastWarnings(context))

        manageSimple { putString("allow_list", "wms.example.com") }
        Provisioning.applyAll(context)
        assertEquals(listOf("wms.example.com"), store.config.profile(Provisioning.MANAGED_PROFILE_ID)!!.allowList)
        assertNull(Provisioning.lastWarnings(context))
    }

    /** A key missing in one of them would count as unknown, and every update of the app would apply the configuration again. */
    @Test
    fun `the app knows the keys of its schema`() {
        val schema = File("src/main/res/xml/app_restrictions.xml").readText()
        val keys = Regex("android:key=\"([^\"]+)\"").findAll(schema).map { it.groupValues[1] }.toSet()
        assertEquals(keys, Provisioning.MANAGED_KEYS - UserManager.KEY_RESTRICTIONS_PENDING)
    }

    private fun manage(configJson: String) = shadowOf(context.getSystemService(RestrictionsManager::class.java))
        .setApplicationRestrictions(Bundle().apply { putString("config_json", configJson) })

    /** What an EMM sends when only the simple fields are filled in. */
    private fun manageSimple(more: Bundle.() -> Unit) = shadowOf(context.getSystemService(RestrictionsManager::class.java))
        .setApplicationRestrictions(
            Bundle().apply {
                putString("start_url", URL)
                putBoolean("kiosk_mode", true)
                more()
            },
        )

    private fun rename(name: String) = store.update { config -> config.copy(profiles = config.profiles.map { it.copy(name = name) }) }

    private fun write(json: String, file: File = this.file) {
        file.parentFile!!.mkdirs()
        file.writeText(json)
        // Each write must look new to the change detection (modification time and size).
        file.setLastModified(System.currentTimeMillis() + json.length * 1000L)
    }

    private companion object {
        const val URL = "https://wms.example.com"
    }
}
