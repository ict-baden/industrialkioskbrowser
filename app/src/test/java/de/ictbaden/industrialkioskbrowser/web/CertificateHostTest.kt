package de.ictbaden.industrialkioskbrowser.web

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** `names.pem` carries every kind of name: `*.hall.example`, `Wms.Example`, an IDN, `10.0.2.2` and `fd00::1`; its CN is `cn-only.example`. */
class CertificateHostTest {

    private fun cert(name: String) = CustomTrust.parseCertificates(File("src/test/resources/certs/$name").readBytes()).single()

    private val names = cert("names.pem")

    @Test
    fun `names match without regard to upper and lower case`() {
        assertTrue(CertificateHost.matches(names, "wms.example"))
        assertTrue(CertificateHost.matches(names, "WMS.example."))
        assertFalse(CertificateHost.matches(names, "a.wms.example"))
        assertFalse(CertificateHost.matches(names, "bank.example"))
    }

    @Test
    fun `a wildcard stands for exactly one label`() {
        assertTrue(CertificateHost.matches(names, "printer.hall.example"))
        assertFalse(CertificateHost.matches(names, "hall.example"))
        assertFalse(CertificateHost.matches(names, "a.printer.hall.example"))
        assertFalse(CertificateHost.matches(names, "printer.hall.example.evil.example"))
        // Part of a label (w*.partial.example) is no wildcard for browsers either.
        assertFalse(CertificateHost.matches(names, "wms.partial.example"))
        assertTrue(CertificateHost.matchesName("*.a.b", "x.a.b"))
        assertFalse(CertificateHost.matchesName("*.a.b", "x.y.a.b"))
        assertFalse(CertificateHost.matchesName("*", "intranet"))
        assertFalse(CertificateHost.matchesName("a.*.b", "a.x.b"))
    }

    @Test
    fun `international names match in both spellings`() {
        assertTrue(CertificateHost.matches(names, "xn--mller-kva.example"))
        assertTrue(CertificateHost.matches(names, "müller.example"))
    }

    @Test
    fun `an address only matches as an address`() {
        assertTrue(CertificateHost.matches(names, "10.0.2.2"))
        assertTrue(CertificateHost.matches(names, "fd00::1"))
        assertTrue(CertificateHost.matches(names, "fd00:0:0:0:0:0:0:1"))
        assertFalse(CertificateHost.matches(names, "10.0.2.3"))
        assertFalse(CertificateHost.matches(names, "fd00::2"))
        assertFalse(CertificateHost.matches(names, "999.0.2.2"))
    }

    @Test
    fun `the common name does not count`() {
        assertFalse(CertificateHost.matches(names, "cn-only.example"))
        assertFalse(CertificateHost.matches(cert("cn-only.pem"), "printer.example"))
    }
}
