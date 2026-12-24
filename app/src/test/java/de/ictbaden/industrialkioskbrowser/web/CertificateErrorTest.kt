package de.ictbaden.industrialkioskbrowser.web

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.http.SslCertificate
import android.net.http.SslError
import android.os.Looper
import android.view.ViewGroup
import android.webkit.SslErrorHandler
import android.webkit.WebResourceRequest
import android.webkit.WebView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ictbaden.industrialkioskbrowser.R
import de.ictbaden.industrialkioskbrowser.config.ConfigStore
import de.ictbaden.industrialkioskbrowser.config.Profile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import org.robolectric.shadows.ShadowSslErrorHandler
import org.robolectric.util.ReflectionHelpers
import java.io.File
import java.util.Date

/** A certificate error of an embedded resource leaves the page alone; one of the page shows the error page. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class CertificateErrorTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private lateinit var webView: WebView

    @Before
    fun setUp() {
        ConfigStore.reset()
        File(context.filesDir, "config.json").delete()
        context.getSharedPreferences("provisioning", Context.MODE_PRIVATE).edit().clear().commit()
        val profile = Profile(id = "tls", name = "TLS", startUrl = PAGE)
        ConfigStore.get(context).update { it.upsert(profile) }
        open()
    }

    @Test
    fun `an image with a bad certificate does not replace the page`() {
        client.shouldInterceptRequest(webView, request("https://self-signed.badssl.com/pixel.png", mainFrame = false))
        sslError("https://self-signed.badssl.com/pixel.png")
        assertNull(shadowOf(webView).lastLoadDataWithBaseURL)
    }

    @Test
    fun `a bad certificate of the page shows the error page`() {
        sslError(PAGE)
        val shown = shadowOf(webView).lastLoadDataWithBaseURL
        assertEquals(StatusPage.BASE_URL, shown.baseUrl)
        assertTrue(shown.data.contains(ErrorCodes.CERTIFICATE))
    }

    @Test
    fun `a redirect to a host with a bad certificate shows the error page`() {
        // Redirects only pass shouldOverrideUrlLoading.
        client.shouldOverrideUrlLoading(webView, request("https://sso.example.org/login", mainFrame = true))
        sslError("https://sso.example.org/login")
        assertEquals(StatusPage.BASE_URL, shadowOf(webView).lastLoadDataWithBaseURL.baseUrl)
    }

    @Test
    fun `a picture from another port of the same host does not replace the page`() {
        sslError("https://wms.example.com:8443/logo.png")
        assertNull(shadowOf(webView).lastLoadDataWithBaseURL)
    }

    @Test
    fun `try again loads the page and not the resource whose certificate failed`() {
        sslError("https://wms.example.com/img/logo.png")
        val shown = shadowOf(webView).lastLoadDataWithBaseURL
        assertTrue(shown.data.contains(ErrorCodes.CERTIFICATE))
        assertFalse(shown.data.contains("logo.png"))
        client.shouldOverrideUrlLoading(webView, request(StatusPage.RETRY_URL, mainFrame = true))
        assertEquals(PAGE, shadowOf(webView).lastLoadedUrl)
    }

    @Test
    fun `the address of a page never gets into the system log`() {
        openWithCompanyCa()
        ShadowLog.clear()
        assertTrue(sslError("https://intranet.example/orders/4711?token=x", SslError.SSL_UNTRUSTED, leaf).wasProceedCalled())
        assertTrue(ShadowLog.getLogs().any { "intranet.example" in it.msg.orEmpty() })
        sslError("https://cdn.example.org/orders/4711?token=x")
        client.shouldOverrideUrlLoading(webView, request("https://sso.example.org/orders/4711?token=x", mainFrame = true))
        sslError("https://sso.example.org/orders/4711?token=x")
        assertEquals(emptyList<String>(), ShadowLog.getLogs().map { it.msg.orEmpty() }.filter { "4711" in it })
    }

    @Test
    fun `a certificate of the configured CA opens the page on its own host`() {
        openWithCompanyCa()
        assertTrue(sslError("https://intranet.example/", SslError.SSL_UNTRUSTED, leaf).wasProceedCalled())
        assertNull(shadowOf(webView).lastLoadDataWithBaseURL)
    }

    @Test
    fun `a certificate of the configured CA for another host shows the error page`() {
        // The WebView only reports "unknown CA" and keeps the wrong name to itself.
        openWithCompanyCa()
        client.shouldOverrideUrlLoading(webView, request("https://bank.example.org/", mainFrame = true))
        val handler = sslError("https://bank.example.org/", SslError.SSL_UNTRUSTED, leaf)
        assertTrue(handler.wasCancelCalled())
        assertFalse(handler.wasProceedCalled())
        val shown = shadowOf(webView).lastLoadDataWithBaseURL
        assertTrue(shown.data.contains(ErrorCodes.CERTIFICATE))
        assertTrue(shown.data.contains(context.getString(R.string.error_cert_mismatch)))
    }

    private val leaf
        get() = SslCertificate(CustomTrust.parseCertificates(File("src/test/resources/certs/leaf.pem").readBytes()).single())

    private fun openWithCompanyCa() {
        val ca = File("src/test/resources/certs/ca.pem").readText()
        ConfigStore.get(context).update { it.copy(global = it.global.copy(trustedCertificates = listOf(ca))) }
        open()
    }

    private fun open() {
        val intent = Intent(context, BrowserActivity::class.java).putExtra(BrowserActivity.EXTRA_PROFILE_ID, "tls")
        val browser = Robolectric.buildActivity(BrowserActivity::class.java, intent).setup().get()
        webView = browser.findViewById<ViewGroup>(R.id.webContainer).getChildAt(0) as WebView
        // What the WebView does before it connects: it asks for the main-frame request.
        client.shouldInterceptRequest(webView, request(PAGE, mainFrame = true))
    }

    private val client get() = shadowOf(webView).webViewClient

    @Suppress("DEPRECATION")
    private fun sslError(
        url: String,
        error: Int = SslError.SSL_EXPIRED,
        certificate: SslCertificate = SslCertificate("CN=test", "CN=test", Date(0), Date(1)),
    ): ShadowSslErrorHandler {
        val handler = ReflectionHelpers.callConstructor(SslErrorHandler::class.java)
        client.onReceivedSslError(webView, handler, SslError(error, certificate, url))
        shadowOf(Looper.getMainLooper()).idle()
        return shadowOf(handler)
    }

    private fun request(url: String, mainFrame: Boolean) = object : WebResourceRequest {
        override fun getUrl(): Uri = Uri.parse(url)
        override fun isForMainFrame() = mainFrame
        override fun isRedirect() = false
        override fun hasGesture() = false
        override fun getMethod() = "GET"
        override fun getRequestHeaders() = emptyMap<String, String>()
    }

    private companion object {
        const val PAGE = "https://wms.example.com/app"
    }
}
