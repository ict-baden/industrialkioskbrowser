package de.ictbaden.industrialkioskbrowser.web

import de.ictbaden.industrialkioskbrowser.config.AppConfig
import de.ictbaden.industrialkioskbrowser.config.Injection
import de.ictbaden.industrialkioskbrowser.config.InjectionTiming
import de.ictbaden.industrialkioskbrowser.config.MatchType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class InjectionScriptsTest {

    private fun regex(pattern: String, css: String) = Injection(urlMatch = pattern, matchType = MatchType.REGEX, css = css)

    @Test
    fun `ignore case becomes a flag of the JavaScript expression`() {
        val script = InjectionScripts.build(listOf(regex("(?i)/pick/", "a{}")), InjectionTiming.DOCUMENT_START, AppConfig())!!
        assertTrue(script, script.contains("""new RegExp("/pick/", "i").test(location.href)"""))
    }

    /**
     * The script itself is run by `tools/injections/test.mjs` (Node); this keeps the copy it reads identical to
     * what the app builds. After a deliberate change copy the text of the failure into the file.
     */
    @Test
    fun `the script checked with Node is the one the app builds`() {
        val injections = listOf(
            regex("/pick/.++", "broken{}"), // accepted by 1.0.1 and older: no regular expression in JavaScript
            regex("(?i)/PICK/", "good{}"),
            Injection(js = "throw new Error('broken script')"),
            Injection(urlMatch = "/pick/", matchType = MatchType.CONTAINS, js = "window.lastBlock = true;"),
        )
        val built = InjectionScripts.build(injections, InjectionTiming.DOCUMENT_START, AppConfig())
        val checked = File("src/test/resources/injections/broken-and-good.js").readText().replace("\r\n", "\n").trimEnd()
        assertEquals(checked, built)
    }

    @Test
    fun `finds what JavaScript does not know`() {
        val cases = mapOf(
            "\\Qhttps://wms.example.com/a\\E" to "\\Q",
            "a\\E" to "\\E",
            "\\Ahttps://" to "\\A",
            "/pick\\Z" to "\\Z",
            "/pick\\z" to "\\z",
            "(?>a|b)c" to "(?>",
            "/a++" to "++",
            "/a*+" to "*+",
            "/a?+" to "?+",
            "/a{2,3}+" to "{2,3}+",
            "(?s)/a.b" to "(?s)",
            "/a(?i)b" to "(?i)",
            "(?i)(?m)^a" to "(?m)",
        )
        for ((pattern, construct) in cases) assertEquals(pattern, construct, InjectionScripts.unsupportedRegex(pattern))
    }

    @Test
    fun `accepts what both know`() {
        listOf(
            "^https://wms\\.example\\.com/pick",
            "(?i)/pick/",
            "/(?:a|b)+/c*?/d+?",
            "/a(?=b)(?!c)(?<=d)(?<!e)(?<name>f)",
            "[*+?]+/[^/]+",
            "a\\++", // an escaped plus, once or more
            "a\\\\Q", // an escaped backslash before the letter Q
            "/a{2}/b{2,}/c{2,3}",
            "[(?>]",
        ).forEach { assertNull(it, InjectionScripts.unsupportedRegex(it)) }
    }
}
