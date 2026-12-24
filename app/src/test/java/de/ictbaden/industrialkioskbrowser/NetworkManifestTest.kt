package de.ictbaden.industrialkioskbrowser

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The merged manifest gives the libraries no way to send usage data to Google: what docs/data-and-privacy.md and the
 * store texts promise. The CI checks the release APK the same way (`.github/scripts/check-manifest.sh`).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class NetworkManifestTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    /** ML Kit hands its statistics to datatransport; without a registered backend ("cct") they are discarded. */
    @Test
    fun `no datatransport upload backend is registered`() {
        val discovery = ComponentName(context, "com.google.android.datatransport.runtime.backends.TransportBackendDiscovery")
        val keys = context.packageManager.getServiceInfo(discovery, PackageManager.GET_META_DATA).metaData?.keySet().orEmpty()
        assertFalse("backends: $keys", keys.any { it.startsWith("backend:") })
    }

    @Test
    fun `the WebView does not send diagnostic data`() {
        val meta = context.packageManager.getApplicationInfo(context.packageName, PackageManager.GET_META_DATA).metaData
        assertTrue("$meta", meta.getBoolean("android.webkit.WebView.MetricsOptOut"))
    }
}
