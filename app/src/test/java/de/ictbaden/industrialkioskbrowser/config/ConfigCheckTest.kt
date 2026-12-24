package de.ictbaden.industrialkioskbrowser.config

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Mistakes an import points out instead of ignoring them. Robolectric because of the Android key names. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ConfigCheckTest {

    private fun parse(profile: String) = ConfigJson.parseWithWarnings("""{"profiles":[{"startUrl":"https://wms.example.com",$profile}]}""")

    private fun assertWarning(expected: String, profile: String) {
        val warnings = parse(profile).warnings
        assertEquals("$profile: $warnings", 1, warnings.size)
        assertTrue(warnings.single(), warnings.single().startsWith(expected))
    }

    @Test
    fun `a typo in allowList is pointed out with the right name`() {
        val parsed = parse(""""allowlist":["wms.example.com"]""")
        assertEquals(listOf("profiles[0].allowlist: unknown field, it is ignored – did you mean allowList?"), parsed.warnings)
        assertTrue(parsed.unknown)
        assertEquals(emptyList<String>(), parsed.config.profiles.single().allowList)
    }

    @Test
    fun `unknown fields are named with their path, comments are not`() {
        assertWarning("profiles[0].kiosk.hidetoolbar: unknown field, it is ignored – did you mean hideToolbar?", """"kiosk":{"hidetoolbar":true}""")
        assertWarning("profiles[0].scanner.data.rules[1].symbology: unknown field", """"scanner":{"data":{"rules":[{},{"symbology":"ean13"}]}}""")
        val commented = """{"${'$'}schema":"x","_comment":"y","version":2,"global":{"_note":1},"profiles":[]}"""
        assertEquals(emptyList<String>(), ConfigJson.parseWithWarnings(commented).warnings)
    }

    @Test
    fun `values that are replaced by the default are pointed out`() {
        assertWarning("profiles[0].scanner.terminator: unknown value, the default is used (none, tab, enter, tab+enter, enter+tab)", """"scanner":{"terminator":"tab-enter"}""")
        assertWarning("profiles[0].scanner.genericIntent: unknown value", """"scanner":{"genericIntent":"disabled"}""")
        assertWarning("profiles[0].scanner.engine: unknown value", """"scanner":{"engine":"laser"}""")
        assertWarning("profiles[0].kiosk.orientation: unknown value", """"kiosk":{"orientation":"hochkant"}""")
        assertWarning("profiles[0].viewport.mode: unknown value", """"viewport":{"mode":"desktop"}""")
        assertWarning("profiles[0].keyboard.soft: unknown value", """"keyboard":{"soft":"off"}""")
        assertWarning("profiles[0].injections[0].match.type: unknown value", """"injections":[{"match":{"url":"/a","type":"glob"},"css":"x"}]""")
        assertWarning("profiles[0].injections[0].when: unknown value", """"injections":[{"when":"later","css":"x"}]""")
        assertWarning("profiles[0].injections[0].position: unknown value", """"injections":[{"position":"footer","html":"x"}]""")
        assertWarning("profiles[0].injections[0].frames: unknown value", """"injections":[{"frames":"every","css":"x"}]""")
        assertWarning("profiles[0].sounds.scanOk: unknown sound", """"sounds":{"scanOk":"ding"}""")
        assertWarning("profiles[0].viewport.textZoom: must be a number from 25 to 400", """"viewport":{"textZoom":"big"}""")
        assertWarning("profiles[0].keyboard.remap[0].key: unknown key name", """"keyboard":{"remap":[{"key":"FOO","send":"x"}]}""")
        assertWarning("profiles[0].keyboard.hotkeys.menu: unknown key name", """"keyboard":{"hotkeys":{"menu":"F99"}}""")
        // Upper and lower case never mattered.
        assertEquals(emptyList<String>(), parse(""""scanner":{"terminator":"TAB+Enter","engine":"Camera"}""").warnings)
    }

    @Test
    fun `switches take true and false only`() {
        assertWarning("profiles[0].allowDownloads: is neither true nor false, the default is used", """"allowDownloads":"no"""")
        assertWarning("profiles[0].kiosk.immersive: is neither true nor false", """"kiosk":{"immersive":1}""")
        val parsed = parse(""""allowDownloads":"false","launchOnStartup":null""")
        assertEquals(emptyList<String>(), parsed.warnings)
        assertFalse(parsed.config.profiles.single().allowDownloads)
        // A newer version would not read it either.
        assertFalse(parse(""""allowDownloads":"no"""").unknown)
    }

    @Test
    fun `a section of the wrong type is pointed out`() {
        assertWarning("profiles[0].scanner: must be an object, it is ignored", """"scanner":[]""")
        assertEquals(
            listOf("global.trustedCertificates: must be an array, it is ignored"),
            ConfigJson.parseWithWarnings("""{"global":{"trustedCertificates":"res:ca.pem"}}""").warnings,
        )
    }

    @Test
    fun `allow list entries nobody can match are pointed out`() {
        assertWarning("profiles[0].allowList[1]: cannot be read as a host, it allows nothing", """"allowList":["wms.example.com","sso.example.org:80a"]""")
        assertWarning("profiles[0].allowList[0]: cannot be read", """"allowList":["wms.example.com, sso.example.org"]""")
        assertWarning("profiles[0].allowList[0]: cannot be read", """"allowList":["ftp://wms.example.com"]""")
        assertWarning("profiles[0].allowList: has no host in it, so every host is allowed", """"allowList":[" "]""")
        assertWarning("profiles[0].allowList: has no host in it, so every host is allowed", """"allowList":""""")
        assertEquals(emptyList<String>(), parse(""""allowList":["*.example.com","https://a.example:8443/x","[fd00::1]:8080","10.0.0.5",""]""").warnings)
        assertEquals(emptyList<String>(), parse(""""allowList":[]""").warnings)
    }

    @Test
    fun `warnings never contain a value and stay short`() {
        val secret = "S3cretPW"
        val parsed = ConfigJson.parseWithWarnings(
            """{"global":{"hideExit":"$secret","adminpassword":"$secret"},"profiles":[{"startUrl":"https://x.example","allowList":["$secret:x"],
               "sounds":{"error":"$secret"},"scanner":{"engine":"$secret"},"${"k".repeat(500)}":1}]}""",
        )
        assertEquals(6, parsed.warnings.size)
        parsed.warnings.forEach { assertFalse(it, it.contains(secret)); assertTrue(it, it.length < 200) }

        val many = parse((1..50).joinToString(",") { """"field$it":1""" }).warnings
        assertEquals(ConfigCheck.MAX_WARNINGS + 1, many.size)
        assertEquals("… and 30 more", many.last())
    }

    @Test
    fun `everything the app writes is known`() {
        val rule = ScanRule(
            name = "GTIN", symbologies = listOf("ean13"), minLength = 1, maxLength = 20, startsWith = "4", pattern = ".*", prefix = "a", suffix = "b",
            case = TextCase.UPPER, stripLeading = 1, stripTrailing = 1, removeSpaces = true, replace = listOf(Replacement("a", "b", regex = true)),
        )
        val profile = Profile(
            id = "p", name = "P", startUrl = "https://wms.example.com", color = "#112233", allowList = listOf("example.com"), userAgent = "UA",
            viewport = ViewportSettings(mode = ViewportMode.FIXED, width = 800, metaOverride = "width=device-width"),
            keyboard = KeyboardSettings(remap = listOf(KeyRemap("F1", "{TAB}")), hotkeys = HotkeyAction.entries.associate { it.key to "F${it.ordinal + 1}" }),
            injections = listOf(
                Injection("/a", MatchType.CONTAINS, "form", InjectionTiming.PAGE_LOADED, allFrames = true, css = "a", js = "b", html = "c", htmlPosition = HtmlPosition.HEAD),
            ),
            errorPages = ErrorPageSettings(template = "x"),
            scanner = ScannerSettings(
                data = ScanDataSettings(suffix = "s", gsReplacement = "|", rules = listOf(rule), replace = listOf(Replacement("a", "b"))),
                ocr = OcrSettings(mode = OcrMode.PATTERN, pattern = ".*"),
            ),
        )
        val hash = PasswordHasher.hash("x")
        val config = AppConfig(
            global = GlobalSettings(hash, hash, hideExit = true, branding = Branding("t", "s", "#112233", "res:logo.png"), trustedCertificates = listOf("sha256:" + "0".repeat(64))),
            resources = mapOf("logo.png" to Resource(byteArrayOf(1), isText = false), "a.css" to Resource("a".toByteArray(), isText = true)),
            profiles = listOf(profile),
        )
        val parsed = ConfigJson.parseWithWarnings(ConfigJson.write(config))
        assertEquals(emptyList<String>(), parsed.warnings)
        assertFalse(parsed.unknown)
        assertEquals(config, parsed.config)
    }
}
