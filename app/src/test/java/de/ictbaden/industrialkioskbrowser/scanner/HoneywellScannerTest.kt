package de.ictbaden.industrialkioskbrowser.scanner

import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The data intent of the Honeywell data collection service, as documented; no Honeywell device was at hand. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class HoneywellScannerTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `the page gets the aim identifier, the rules the exact type`() {
        // EAN-13 and UPC-A share ]E0; a UPC-A with a leading zero even has the length of an EAN-13.
        val upca = scan("0036000291452", aimId = "]E0", codeId = "c")
        assertEquals("]E0", upca.symbology)
        assertEquals("upca", upca.canonicalSymbology)
        assertEquals("ean13", scan("4006381333931", aimId = "]E0", codeId = "d").canonicalSymbology)
        assertEquals("ean8", scan("40170725", aimId = "]E4", codeId = "D").canonicalSymbology)
        assertEquals("databarlimited", scan("0104006381333931", aimId = "]e0", codeId = "{").canonicalSymbology)
    }

    @Test
    fun `one of the two identifiers is enough`() {
        assertEquals("ean13", scan("4006381333931", aimId = "]E0", codeId = null).canonicalSymbology)
        val codeIdOnly = scan("ABC-1", aimId = null, codeId = "j")
        assertEquals("j", codeIdOnly.symbology)
        assertEquals("code128", codeIdOnly.canonicalSymbology)
        assertEquals("code128", scan("ABC-1", aimId = "]C0", codeId = "?").canonicalSymbology)
        assertEquals(null, scan("ABC-1", aimId = null, codeId = null).canonicalSymbology)
    }

    private fun scan(data: String, aimId: String?, codeId: String?): ScanResult {
        val scans = mutableListOf<ScanResult>()
        val scanner = HoneywellScanner(context)
        scanner.start { scans += it }
        context.sendBroadcast(
            Intent("${context.packageName}.HONEYWELL_SCAN").setPackage(context.packageName)
                .putExtra("data", data).putExtra("aimId", aimId).putExtra("codeId", codeId),
        )
        shadowOf(Looper.getMainLooper()).idle()
        scanner.stop()
        return scans.single()
    }
}
