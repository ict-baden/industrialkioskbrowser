package de.ictbaden.industrialkioskbrowser.web

import de.ictbaden.industrialkioskbrowser.config.ConfigException
import de.ictbaden.industrialkioskbrowser.config.ConfigJson
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.security.cert.X509Certificate
import java.util.Date

/** Fixtures in src/test/resources/certs: a company CA, a server certificate it signed, a self-signed one. */
class CustomTrustTest {

    private fun text(name: String) = File("src/test/resources/certs/$name").readText()
    private fun cert(name: String) = CustomTrust.parseCertificates(text(name).toByteArray()).single()

    private val ca = text("ca.pem")
    private val leaf = cert("leaf.pem")
    private val selfSigned = cert("selfsigned.pem")
    private val pin = text("selfsigned.sha256").trim()

    private fun CustomTrust.accepts(server: X509Certificate, host: String = HOST, now: Date = Date()) =
        check(server, host, now) == CustomTrust.Verdict.TRUSTED

    @Test
    fun `server certificate signed by the configured CA is accepted for its own host`() {
        val trust = CustomTrust.from(listOf(ca), emptyMap())
        assertTrue(trust.accepts(leaf))
        // The certificate of one server of the company must not open every other address.
        assertEquals(CustomTrust.Verdict.WRONG_HOST, trust.check(leaf, "bank.example.org"))
        assertEquals(CustomTrust.Verdict.WRONG_HOST, trust.check(leaf, null))
    }

    @Test
    fun `a fingerprint counts whatever the name and the dates, it is exactly this certificate`() {
        val trust = CustomTrust.from(listOf("sha256:${CustomTrust.fingerprint(leaf)}"), emptyMap())
        assertTrue(trust.accepts(leaf, "10.0.0.5", Date(leaf.notAfter.time + 86_400_000L)))
    }

    @Test
    fun `the certificate of a device as an entry is trusted itself, but is no CA`() {
        val device = cert("no-ca.pem")
        val trust = CustomTrust.from(listOf(text("no-ca.pem")), emptyMap())
        assertTrue(trust.accepts(device, "10.0.0.5"))
        assertFalse(trust.accepts(device, "10.0.0.5", Date(device.notAfter.time + 86_400_000L)))
        // Signed with the key of the device: a valid signature, but the device is no CA.
        assertEquals(CustomTrust.Verdict.UNKNOWN, trust.check(cert("signed-by-no-ca.pem"), "bank.example"))
    }

    @Test
    fun `an old root without a CA field still vouches for its servers`() {
        assertEquals(1, cert("ca-v1.pem").version)
        val trust = CustomTrust.from(listOf(text("ca-v1.pem")), emptyMap())
        assertTrue(trust.accepts(cert("leaf-v1.pem"), "old.example"))
        assertEquals(CustomTrust.Verdict.WRONG_HOST, trust.check(cert("leaf-v1.pem"), "bank.example"))
    }

    @Test
    fun `other certificates are not`() {
        val trust = CustomTrust.from(listOf(ca), emptyMap())
        assertFalse(trust.accepts(selfSigned))
        assertFalse(CustomTrust.from(emptyList(), emptyMap()).accepts(leaf))
        // The CA itself is not a pin for its servers' certificates.
        assertFalse(CustomTrust.from(listOf("sha256:" + "0".repeat(64)), emptyMap()).accepts(leaf))
    }

    @Test
    fun `expired server certificate is refused even with the right CA`() {
        val farFuture = Date(leaf.notAfter.time + 86_400_000L)
        assertFalse(CustomTrust.from(listOf(ca), emptyMap()).accepts(leaf, now = farFuture))
    }

    @Test
    fun `self-signed device is accepted by its fingerprint, with or without colons`() {
        assertTrue(CustomTrust.from(listOf("sha256:$pin"), emptyMap()).accepts(selfSigned))
        val colons = pin.uppercase().chunked(2).joinToString(":")
        assertTrue(CustomTrust.from(listOf("SHA256:$colons"), emptyMap()).accepts(selfSigned))
        assertEquals(pin, CustomTrust.fingerprint(selfSigned))
    }

    @Test
    fun `broken entries are rejected with their index`() {
        listOf("sha256:abc", "-----BEGIN CERTIFICATE-----\nnope\n-----END CERTIFICATE-----", "res:missing").forEach { bad ->
            try {
                CustomTrust.from(listOf(ca, bad), emptyMap())
                fail("accepted $bad")
            } catch (e: ConfigException) {
                assertTrue(e.message!!, e.message!!.contains("global.trustedCertificates[1]"))
            }
        }
    }

    @Test
    fun `config round trip, also as resource and in the compact export`() {
        val json = JSONObject()
            .put("global", JSONObject().put("trustedCertificates", JSONArray(listOf(ca, "sha256:$pin", "res:company-ca"))))
            .put("resources", JSONObject().put("company-ca", JSONObject().put("text", ca)))
            .put("profiles", JSONArray().put(JSONObject().put("id", "p").put("name", "P").put("startUrl", "https://intranet.example")))
        val config = ConfigJson.parse(json.toString())
        assertEquals(3, config.global.trustedCertificates.size)
        assertEquals(config, ConfigJson.parse(ConfigJson.write(config)))
        assertEquals(ConfigJson.write(config), ConfigJson.write(ConfigJson.parse(ConfigJson.writeCompact(config))))
        val trust = CustomTrust.from(config.global.trustedCertificates, config.resources)
        assertTrue(trust.accepts(leaf) && trust.accepts(selfSigned))
    }

    @Test
    fun `pem written by the import parses again`() {
        val again = CustomTrust.parseCertificates(CustomTrust.toPem(leaf).toByteArray()).single()
        assertEquals(leaf, again)
    }

    private companion object {
        /** The name in `leaf.pem`. */
        const val HOST = "intranet.example"
    }
}
