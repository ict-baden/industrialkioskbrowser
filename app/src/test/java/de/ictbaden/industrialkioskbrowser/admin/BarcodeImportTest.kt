package de.ictbaden.industrialkioskbrowser.admin

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ictbaden.industrialkioskbrowser.R
import de.ictbaden.industrialkioskbrowser.config.ConfigStore
import de.ictbaden.industrialkioskbrowser.scanner.CameraScanActivity
import org.junit.Assert.assertEquals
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

/** *Import from barcode* with the camera, which is a screen of its own above the settings. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class BarcodeImportTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        ConfigStore.reset()
        File(context.filesDir, "config.json").delete()
        ShadowDialog.reset()
        shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, true)
    }

    @Test
    fun `the code asks for confirmation`() {
        val admin = open()
        deliver(admin, startCamera(admin))
        assertConfirmation()
    }

    @Test
    fun `the code is not lost when the device is turned under the camera`() {
        val before = open()
        val request = startCamera(before)
        val state = Bundle()
        before.pause().stop().saveInstanceState(state).destroy()
        ShadowDialog.reset()
        val after = Robolectric.buildActivity(AdminActivity::class.java).create(state).start().restoreInstanceState(state)
        deliver(after, request)
        after.resume()
        assertConfirmation()
    }

    private fun open() = Robolectric.buildActivity(AdminActivity::class.java).setup().also { idle() }

    /** Taps *Import from barcode*; returns the request code the camera answers to. */
    private fun startCamera(admin: ActivityController<AdminActivity>): Int {
        val label = context.getString(R.string.import_barcode)
        var row = views(admin.get().window.decorView).first { it is TextView && it.text.toString() == label }
        while (!row.hasOnClickListeners()) row = row.parent as View
        row.performClick()
        idle()
        val camera = shadowOf(admin.get()).nextStartedActivityForResult
        assertEquals(CameraScanActivity::class.java.name, camera.intent.component?.className)
        return camera.requestCode
    }

    private fun deliver(admin: ActivityController<AdminActivity>, request: Int) {
        val json = """{"profiles":[{"id":"wms","startUrl":"https://wms.example.com"}]}"""
        admin.get().activityResultRegistry.dispatchResult(request, Activity.RESULT_OK, Intent().putExtra("data", json))
        idle()
    }

    private fun assertConfirmation() {
        val texts = views(ShadowDialog.getLatestDialog().window!!.decorView).filterIsInstance<TextView>().map { it.text.toString() }
        assertTrue(texts.toString(), context.getString(R.string.import_confirm_title) in texts)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun views(view: View): List<View> =
        listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()
}
