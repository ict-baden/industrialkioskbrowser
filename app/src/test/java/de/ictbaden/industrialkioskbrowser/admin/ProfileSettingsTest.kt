package de.ictbaden.industrialkioskbrowser.admin

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.material.textfield.TextInputLayout
import de.ictbaden.industrialkioskbrowser.R
import de.ictbaden.industrialkioskbrowser.config.AppConfig
import de.ictbaden.industrialkioskbrowser.config.ConfigStore
import de.ictbaden.industrialkioskbrowser.config.GlobalSettings
import de.ictbaden.industrialkioskbrowser.config.IdleSettings
import de.ictbaden.industrialkioskbrowser.config.OcrMode
import de.ictbaden.industrialkioskbrowser.config.PasswordHasher
import de.ictbaden.industrialkioskbrowser.config.Profile
import de.ictbaden.industrialkioskbrowser.config.Resource
import de.ictbaden.industrialkioskbrowser.config.ViewportMode
import de.ictbaden.industrialkioskbrowser.config.ViewportSettings
import de.ictbaden.industrialkioskbrowser.provisioning.Provisioning
import de.ictbaden.industrialkioskbrowser.web.ErrorCodes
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
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.io.File

/** Whatever is entered in the settings, the app must be able to read it again after a restart. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ProfileSettingsTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val scanner get() = ConfigStore.get(context).config.profile("wms")!!.scanner
    private lateinit var saved: AppConfig

    @Before
    fun setUp() {
        ConfigStore.reset()
        listOf("config.json", "config.json.bak", "config.json.broken").forEach { File(context.filesDir, it).delete() }
        context.getSharedPreferences("provisioning", Context.MODE_PRIVATE).edit().clear().commit()
        ShadowDialog.reset()
        saved = ConfigStore.get(context).update {
            AppConfig(
                global = GlobalSettings(adminPasswordHash = PasswordHasher.hash("secret"), hideExit = true),
                resources = mapOf("beep.wav" to Resource(byteArrayOf(1), isText = false)),
                profiles = listOf(Profile("wms", "WMS", "https://wms.example.com/app")),
            )
        }
    }

    @Test
    fun `the automatic text recognition is not saved without a pattern`() {
        val activity = open()
        click(activity, R.string.ocr_mode)
        dialog().listView.performItemClick(null, OcrMode.PATTERN.ordinal, OcrMode.PATTERN.ordinal.toLong())
        idle()
        val pattern = dialog()
        save(pattern)
        assertEquals(context.getString(R.string.ocr_pattern_required), field(pattern).error?.toString())
        assertTrue(pattern.isShowing)
        assertNothingLost()

        field(pattern).editText!!.setText("[A-Z]{2}\\d{6}")
        save(pattern)
        assertFalse(pattern.isShowing)
        ConfigStore.reset()
        assertEquals(OcrMode.PATTERN, scanner.ocr.mode)
        assertEquals("[A-Z]{2}\\d{6}", scanner.ocr.pattern)
    }

    @Test
    fun `a sound that does not exist is not saved`() {
        for (title in listOf(R.string.sound_scan_ok, R.string.sound_error)) {
            val activity = open()
            click(activity, title)
            val dialog = dialog()
            for (invalid in listOf("res:missing.wav", "ding", "tone:1000", "tone:")) {
                field(dialog).editText!!.setText(invalid)
                save(dialog)
                assertEquals(invalid, context.getString(R.string.sound_invalid), field(dialog).error?.toString())
                assertNothingLost()
            }
            field(dialog).editText!!.setText("res:beep.wav")
            save(dialog)
            assertFalse(dialog.isShowing)
            ConfigStore.reset()
            assertEquals("wms", ConfigStore.get(context).config.profiles.single().id)
        }
        assertEquals("res:beep.wav", ConfigStore.get(context).config.profiles.single().sounds.scanOk)
        assertEquals("res:beep.wav", ConfigStore.get(context).config.profiles.single().sounds.error)
    }

    @Test
    fun `inactivity and automatic reload can be set on the device`() {
        val activity = open()
        click(activity, R.string.idle_minutes)
        val dialog = dialog()
        field(dialog).editText!!.setText("1441")
        save(dialog)
        assertEquals(context.getString(R.string.value_range, 0, 1440), field(dialog).error?.toString())
        field(dialog).editText!!.setText("10")
        save(dialog)
        assertFalse(dialog.isShowing)
        click(activity, R.string.idle_clear_data)
        click(activity, R.string.auto_retry)
        ConfigStore.reset()
        val profile = ConfigStore.get(context).config.profile("wms")!!
        assertEquals(IdleSettings(minutes = 10, clearData = true), profile.idle)
        assertFalse(profile.errorPages.autoRetry)
    }

    @Test
    fun `a change that could not be read again is reported instead of saved`() {
        val activity = open()
        val changed = activity.saveConfig { config ->
            config.copy(profiles = config.profiles.map { it.copy(viewport = ViewportSettings(mode = ViewportMode.FIXED)) })
        }
        assertFalse(changed)
        idle()
        assertTrue(texts(dialog().window!!.decorView).any { ErrorCodes.IMPORT_INVALID in it.text })
        assertNothingLost()
    }

    @Test
    fun `the import shows what was not understood before and after it`() {
        val activity = Robolectric.buildActivity(AdminActivity::class.java).setup().get()
        activity.confirmImport("""{"profiles":[{"id":"new","startUrl":"https://wms.example.com","allowlist":["wms.example.com"]}]}""")
        idle()
        val dialog = dialog()
        assertTrue(texts(dialog.window!!.decorView).any { "profiles[0].allowlist: unknown field" in it.text })
        assertNull(row(activity, R.string.last_configuration_notes))
        save(dialog)
        assertEquals("new", ConfigStore.get(context).config.profiles.single().id)
        assertNotNull(row(activity, R.string.last_configuration_notes))

        // A clean configuration takes the notes away again.
        activity.confirmImport("""{"profiles":[{"id":"clean","startUrl":"https://wms.example.com"}]}""")
        idle()
        save(dialog())
        assertNull(Provisioning.lastWarnings(context))
        assertNull(row(activity, R.string.last_configuration_notes))
    }

    /** Neither now nor after a restart of the app. */
    private fun assertNothingLost() {
        assertEquals(saved.global, ConfigStore.get(context).config.global)
        ConfigStore.reset()
        assertEquals(saved.global, ConfigStore.get(context).config.global)
        assertEquals("wms", ConfigStore.get(context).config.profiles.single().id)
    }

    private fun open(): Activity {
        // As the list of profiles opens it.
        val admin = Robolectric.buildActivity(AdminActivity::class.java).setup().get()
        ProfileSettingsActivity.open(admin, "wms")
        val intent = shadowOf(admin).nextStartedActivity
        return Robolectric.buildActivity(ProfileSettingsActivity::class.java, intent).setup().get()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun dialog() = ShadowDialog.getLatestDialog() as AlertDialog

    private fun save(dialog: AlertDialog) {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        idle()
    }

    private fun field(dialog: AlertDialog) = views(dialog.window!!.decorView).filterIsInstance<TextInputLayout>().first()

    private fun row(activity: Activity, @StringRes title: Int): View? =
        texts(activity.window.decorView).firstOrNull { it.text.toString() == context.getString(title) }

    private fun click(activity: Activity, @StringRes title: Int) {
        var view = row(activity, title)!!
        while (!view.hasOnClickListeners()) view = view.parent as View
        view.performClick()
        idle()
    }

    private fun texts(view: View) = views(view).filterIsInstance<TextView>()

    private fun views(view: View): List<View> =
        listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()
}
