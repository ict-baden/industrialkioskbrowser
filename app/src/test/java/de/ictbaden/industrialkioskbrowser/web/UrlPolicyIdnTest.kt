package de.ictbaden.industrialkioskbrowser.web

import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ictbaden.industrialkioskbrowser.config.Profile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Host names with umlauts; needs the ICU of Android, unlike the rest of [UrlPolicyTest]. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class UrlPolicyIdnTest {
    private val profile = Profile(id = "m", name = "M", startUrl = "https://lager.müller.de/", allowList = listOf("*.Müller.de"))

    @Test
    fun `an umlaut domain is allowed as the WebView reports it`() {
        assertTrue(UrlPolicy.isAllowed("https://lager.xn--mller-kva.de/", profile))
        assertTrue(UrlPolicy.isAllowed("https://lager.müller.de/x", profile))
        assertTrue(UrlPolicy.isAllowed("https://xn--mller-kva.de:8443/", profile))
        assertFalse(UrlPolicy.isAllowed("https://mueller.de/", profile))
        assertFalse(UrlPolicy.isAllowed("https://xn--mller-kva.de.evil.example/", profile))
        assertTrue(HttpAuthPolicy.mayAsk("lager.xn--mller-kva.de", profile))
    }

    @Test
    fun `the start URL alone is enough, and the entry may be written in ascii`() {
        assertTrue(UrlPolicy.isAllowed("https://lager.xn--mller-kva.de/", profile.copy(allowList = listOf("sso.example.org"))))
        assertTrue(UrlPolicy.isAllowed("https://lager.xn--mller-kva.de/", profile.copy(allowList = listOf("xn--mller-kva.de"))))
        assertFalse(UrlPolicy.isAllowed("https://xn--mller-kva.de/", profile.copy(allowList = listOf("sso.example.org"))))
    }

    @Test
    fun `origin rules of the JavaScript API are ascii`() {
        val rules = UrlPolicy.bridgeOriginRules(profile)
        assertTrue(rules.toString(), "https://xn--mller-kva.de" in rules && "https://*.xn--mller-kva.de" in rules)
        assertTrue(rules.toString(), rules.all { rule -> rule.all { it.code < 128 } })
    }

    @Test
    fun `a sharp s is not another name for ss`() {
        // Two domains that can belong to two owners.
        val street = profile.copy(startUrl = "https://straße.de/", allowList = listOf("straße.de"))
        assertEquals("xn--strae-oqa.de", UrlPolicy.hostOf(street.startUrl))
        assertTrue(UrlPolicy.isAllowed("https://xn--strae-oqa.de/", street))
        assertFalse(UrlPolicy.isAllowed("https://strasse.de/", street))
    }

    @Test
    fun `a name that cannot be converted allows nothing`() {
        val broken = profile.copy(startUrl = "https://wms.example.com/", allowList = listOf("xn--ü.de"))
        assertFalse(UrlPolicy.isAllowed("https://example.org/", broken))
        assertTrue(UrlPolicy.isAllowed("https://wms.example.com/", broken))
    }
}
