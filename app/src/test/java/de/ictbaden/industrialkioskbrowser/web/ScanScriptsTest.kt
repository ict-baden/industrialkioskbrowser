package de.ictbaden.industrialkioskbrowser.web

import de.ictbaden.industrialkioskbrowser.config.ScanTerminator
import de.ictbaden.industrialkioskbrowser.scanner.ScanResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanScriptsTest {

    @Test
    fun `javascript templates get a quoted string literal`() {
        assertEquals(
            "javascript:lookup(\"A\\\"B\")",
            ScanScripts.applyTemplate("javascript:lookup(%s)", "A\"B"),
        )
    }

    @Test
    fun `url templates get url encoded data`() {
        assertEquals(
            "https://wms.test/item?code=A%26B+1",
            ScanScripts.applyTemplate("https://wms.test/item?code=%s", "A&B 1"),
        )
    }

    @Test
    fun `scan data is embedded as json`() {
        val script = ScanScripts.deliver(ScanResult("</script>'\n", "CODE128", "test", 1), injectIntoFocusedField = true)
        assertTrue(script.contains("\"data\":\"<\\/script>'\\n\""))
        assertTrue(script.trimEnd().endsWith(", true, true, false)"))
    }

    @Test
    fun `decodes evaluateJavascript string results`() {
        assertEquals("inserted", ScanScripts.decodeStringResult("\"inserted\""))
        assertNull(ScanScripts.decodeStringResult("null"))
        assertNull(ScanScripts.decodeStringResult(null))
    }

    @Test
    fun `parses collected meta tags`() {
        val tags = ScanScripts.parseMetaTags("\"[[\\\"scanner\\\",\\\"Disable\\\"],[\\\"scannernavigate\\\",\\\"javascript:f(%s)\\\"]]\"")
        assertEquals(listOf("scanner" to "Disable", "scannernavigate" to "javascript:f(%s)"), tags)
    }

    @Test
    fun `meta tags configure page policy`() {
        val policy = PagePolicy.fromMetaTags(listOf("Scanner" to "Enable, AutoTabAndEnter", "ScannerNavigate" to "https://x/%s"))
        assertEquals(true, policy.scannerEnabled)
        assertEquals(ScanTerminator.TAB_ENTER, policy.terminator)
        assertEquals("https://x/%s", policy.navigateTemplate)

        assertEquals(false, PagePolicy.fromMetaTags(listOf("scanner" to "Suspend")).scannerEnabled)
        assertEquals(ScanTerminator.NONE, PagePolicy.fromMetaTags(listOf("scanner" to "NoAuto")).terminator)
        assertEquals(PagePolicy.NONE, PagePolicy.fromMetaTags(listOf("viewport" to "width=device-width")))
    }

    @Test
    fun `navigation targets ignore leading spaces and resolve relative addresses`() {
        assertEquals(
            ScanScripts.Target.Script("lookup(\"4006\")"),
            ScanScripts.navigationTarget("  javascript:lookup(%s)", "4006", "https://wms.example.com/a"),
        )
        assertEquals(
            ScanScripts.Target.Address("https://wms.example.com/item?code=A%2BB"),
            ScanScripts.navigationTarget(" /item?code=%s", "A+B", "https://wms.example.com/list/x"),
        )
        assertEquals(
            ScanScripts.Target.Address("https://other.example.org/%3Cx%3E"),
            ScanScripts.navigationTarget("https://other.example.org/%s", "<x>", null),
        )
    }

    @Test
    fun `a relative target does not depend on the characters of the current address`() {
        // Chromium leaves | ^ { } [ ] in an address, java.net.URI refuses them.
        fun target(template: String, current: String?) =
            (ScanScripts.navigationTarget(template, "4711", current) as ScanScripts.Target.Address).url
        for (query in listOf("?f=a|b", "?f={1}", "?f=^x", "?f=[1]#a|b", "#/list|1", "")) {
            assertEquals("https://wms.example.com/item?code=4711", target("/item?code=%s", "https://wms.example.com/app/list$query"))
            assertEquals("https://wms.example.com/app/item?code=4711", target("item?code=%s", "https://wms.example.com/app/list$query"))
            assertEquals("https://wms.example.com/app/list?code=4711", target("?code=%s", "https://wms.example.com/app/list$query"))
        }
        assertEquals("https://wms.example.com:8443/a|b/x/4711", target("x/%s", "https://wms.example.com:8443/a|b/list"))
        assertEquals("https://wms.example.com/app?f=1#/item/4711", target("#/item/%s", "https://wms.example.com/app?f=1#/list"))
        assertEquals("https://wms.example.com/item/4711", target("item/%s", "https://wms.example.com"))
        assertEquals("https://cdn.example.com/4711", target("//cdn.example.com/%s", "https://wms.example.com/app"))
        assertEquals("http://other.example.org/a|b/4711", target("http://other.example.org/a|b/%s", "https://wms.example.com/app?f=a|b"))
        // Nothing to resolve against: the allow list refuses it, as before.
        assertEquals("/item?code=4711", target("/item?code=%s", null))
        assertEquals("/item?code=4711", target("/item?code=%s", "about:blank"))
    }

    @Test
    fun `selected text in fields without a selection range is replaced`() {
        // What the script does in a page is checked in Chrome: tools/scan-scripts/test.mjs.
        val script = ScanScripts.deliver(ScanResult("A", null, "test", 1), injectIntoFocusedField = true, markInsert = true)
        assertTrue(script.contains("start === null ? (allSelected(el) ? '' : value) + scan.data"))
        assertTrue(script.contains("cur.selectionStart === null ? allSelected(cur)"))
    }

    @Test
    fun `a retry only inserts, without dispatching the scan event again`() {
        val first = ScanScripts.deliver(ScanResult("A", null, "test", 1), injectIntoFocusedField = true)
        val retry = ScanScripts.deliver(ScanResult("A", null, "test", 1), injectIntoFocusedField = true, dispatch = false)
        assertTrue(first.trimEnd().endsWith(", true, true, false)"))
        assertTrue(retry.trimEnd().endsWith(", true, false, false)"))
        val marked = ScanScripts.deliver(ScanResult("A", null, "test", 1), injectIntoFocusedField = true, markInsert = true)
        assertTrue(marked.trimEnd().endsWith(", true, true, true)"))
        assertTrue(marked.contains("return 'pending'"))
        assertTrue(retry.contains("if (dispatch)"))
    }

    @Test
    fun `parses the delivery result with the busy hint`() {
        assertEquals(ScanScripts.Delivery("inserted", false), ScanScripts.parseDelivery("\"inserted\""))
        assertEquals(ScanScripts.Delivery("handled", true), ScanScripts.parseDelivery("\"handled busy\""))
        assertEquals(ScanScripts.Delivery("nofield", false), ScanScripts.parseDelivery("\"nofield\""))
        assertEquals(ScanScripts.Delivery(null, false), ScanScripts.parseDelivery("null"))
    }
}
