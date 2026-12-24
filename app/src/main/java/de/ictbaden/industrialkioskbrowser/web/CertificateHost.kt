package de.ictbaden.industrialkioskbrowser.web

import java.net.IDN
import java.net.InetAddress
import java.security.cert.X509Certificate

/**
 * Whether a server certificate was issued for a host, by the rules browsers use (RFC 6125). The WebView
 * reports only the most serious problem of a certificate: with an unknown CA it does not say that the
 * name is wrong as well, so a certificate from `global.trustedCertificates` has to be checked here.
 */
object CertificateHost {
    private const val DNS_NAME = 2
    private const val IP_ADDRESS = 7

    /**
     * True when one of the names in `subjectAltName` is [host]. The common name (CN) does not count: browsers
     * have ignored it for years, and the WebView refuses such certificates for every other CA, too.
     */
    fun matches(certificate: X509Certificate, host: String): Boolean {
        val names = runCatching { certificate.subjectAlternativeNames }.getOrNull().orEmpty()
        val address = address(host)
        return names.any { entry ->
            val value = entry.getOrNull(1) as? String ?: return@any false
            when (entry.getOrNull(0)) {
                DNS_NAME -> address == null && matchesName(value, host)
                IP_ADDRESS -> address != null && address == address(value)
                else -> false
            }
        }
    }

    /** `*` stands for exactly one label and only for the whole first one: `*.example.com` is `a.example.com`, not `a.b.example.com`. */
    internal fun matchesName(pattern: String, host: String): Boolean {
        val wanted = ascii(host) ?: return false
        val name = pattern.trim().trimEnd('.')
        if (!name.startsWith("*.")) return '*' !in name && ascii(name) == wanted
        val parent = ascii(name.removePrefix("*.")) ?: return false
        return parent.isNotEmpty() && '*' !in parent && wanted.substringAfter('.', "") == parent && !wanted.startsWith(".")
    }

    private fun ascii(name: String): String? =
        runCatching { IDN.toASCII(name.trim().trimEnd('.')).lowercase() }.getOrNull()?.ifEmpty { null }

    /** An IP address literal, `null` for a name. Never asks the DNS. */
    private fun address(text: String): InetAddress? = runCatching {
        if (':' in text) return@runCatching InetAddress.getByName(text)
        val parts = text.split('.').map { part -> part.takeIf { it.length in 1..3 && it.all { c -> c in '0'..'9' } }?.toInt() }
        if (parts.size != 4 || parts.any { it == null || it > 255 }) null else InetAddress.getByAddress(ByteArray(4) { parts[it]!!.toByte() })
    }.getOrNull()
}
