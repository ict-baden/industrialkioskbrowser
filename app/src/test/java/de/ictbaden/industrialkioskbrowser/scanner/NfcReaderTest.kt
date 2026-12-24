package de.ictbaden.industrialkioskbrowser.scanner

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import android.os.Looper
import android.os.VibratorManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ictbaden.industrialkioskbrowser.config.NfcRead
import de.ictbaden.industrialkioskbrowser.config.NfcSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class NfcReaderTest {

    private lateinit var activity: Activity
    private val vibrator get() = shadowOf(activity.getSystemService(VibratorManager::class.java).defaultVibrator)

    @Before
    fun setUp() {
        val packages = ApplicationProvider.getApplicationContext<Context>().packageManager
        shadowOf(packages).setSystemFeature(PackageManager.FEATURE_NFC, true)
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    }

    @Test
    fun `a tag that is entered is confirmed`() {
        assertEquals(1, tag(taken = true))
        assertTrue(vibrator.isVibrating)
    }

    @Test
    fun `a tag that is ignored because the scanner is off is not confirmed`() {
        assertEquals(1, tag(taken = false))
        assertFalse(vibrator.isVibrating)
    }

    /** Number of tags handed over; [taken] is the answer to them. */
    private fun tag(taken: Boolean): Int {
        var tags = 0
        val reader = NfcReader(activity, onScan = { tags++; taken }, onEmpty = {})
        reader.start(NfcSettings(enabled = true, read = NfcRead.UID, vibrate = true))
        shadowOf(NfcAdapter.getDefaultAdapter(activity)).dispatchTagDiscovered(tagWithId())
        shadowOf(Looper.getMainLooper()).idle()
        reader.release()
        return tags
    }

    /** The mock tag of Robolectric has no ID, so nothing would be read from it. */
    private fun tagWithId(): Tag = ReflectionHelpers.callStaticMethod(
        Tag::class.java, "createMockTag",
        ClassParameter.from(ByteArray::class.java, byteArrayOf(4, 1, 2, 3)),
        ClassParameter.from(IntArray::class.java, intArrayOf()),
        ClassParameter.from(Array<Bundle>::class.java, emptyArray<Bundle>()),
        ClassParameter.from(Long::class.javaPrimitiveType, 0L),
    )
}
