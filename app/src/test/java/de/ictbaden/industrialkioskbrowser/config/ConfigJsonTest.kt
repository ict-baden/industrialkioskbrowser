package de.ictbaden.industrialkioskbrowser.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ConfigJsonTest {

    @Test
    fun `parses full configuration and hashes plain passwords`() {
        val config = ConfigJson.parse(
            """
            {
              "version": 1,
              "global": { "adminPassword": "secret", "hideExit": true },
              "profiles": [{
                "id": "warehouse",
                "name": "Warehouse",
                "startUrl": "https://wms.example.com",
                "allowList": ["example.com", " "],
                "launchOnStartup": true,
                "textZoom": 1000,
                "kiosk": { "hideToolbar": true, "orientation": "landscape" },
                "scanner": { "terminator": "tab+enter", "injectIntoFocusedField": false }
              }]
            }
            """,
        )
        assertTrue(PasswordHasher.verify("secret", config.global.adminPasswordHash))
        assertNull(config.global.exitPasswordHash)
        assertTrue(config.global.hideExit)

        val profile = config.profiles.single()
        assertEquals("warehouse", profile.id)
        assertEquals(listOf("example.com"), profile.allowList)
        assertTrue(profile.launchOnStartup)
        assertEquals(400, profile.viewport.textZoom)
        assertTrue(profile.kiosk.hideToolbar)
        assertTrue(profile.kiosk.keepScreenOn)
        assertEquals(ScreenOrientation.LANDSCAPE, profile.kiosk.orientation)
        assertEquals(ScanTerminator.TAB_ENTER, profile.scanner.terminator)
        assertFalse(profile.scanner.injectIntoFocusedField)
    }

    @Test
    fun `automatic reload is on unless it is switched off`() {
        fun parse(errorPages: String) = ConfigJson.parse("""{"profiles":[{"startUrl":"https://a.test"$errorPages}]}""")
        // A configuration from before 1.1.0 does not know the field.
        assertTrue(parse("").profiles.single().errorPages.autoRetry)
        assertTrue(parse(""","errorPages":{"showHttpErrors":true}""").profiles.single().errorPages.autoRetry)
        assertFalse(ConfigJson.writeCompact(parse("")).contains("autoRetry"))
        val off = parse(""","errorPages":{"autoRetry":false}""")
        assertFalse(off.profiles.single().errorPages.autoRetry)
        assertEquals(off, ConfigJson.parse(ConfigJson.write(off)))
        assertEquals(off, ConfigJson.parse(ConfigJson.writeCompact(off)))
    }

    @Test
    fun `idle is off by default and limited to a day`() {
        fun parse(idle: String) = ConfigJson.parse("""{"profiles":[{"startUrl":"https://a.test","idle":$idle}]}""")
        assertEquals(IdleSettings(minutes = 0, warnSeconds = 15, clearData = false), ConfigJson.parse("""{"profiles":[{"startUrl":"https://a.test"}]}""").profiles.single().idle)
        val config = parse("""{"minutes":1440,"warnSeconds":0,"clearData":true}""")
        assertEquals(IdleSettings(minutes = 1440, warnSeconds = 0, clearData = true), config.profiles.single().idle)
        assertEquals(config, ConfigJson.parse(ConfigJson.write(config)))
        assertEquals(config, ConfigJson.parse(ConfigJson.writeCompact(config)))
        assertFalse(ConfigJson.writeCompact(parse("{}")).contains("idle"))
        for ((idle, where) in listOf(
            """{"minutes":1441}""" to "profiles[0].idle.minutes must be a whole number from 0 to 1440",
            """{"minutes":"10"}""" to "profiles[0].idle.minutes",
            """{"minutes":10,"warnSeconds":121}""" to "profiles[0].idle.warnSeconds must be a whole number from 0 to 120",
        )) {
            try {
                parse(idle)
                fail(idle)
            } catch (e: ConfigException) {
                assertTrue(e.message, e.message!!.contains(where))
            }
        }
    }

    @Test
    fun `write and parse round trip`() {
        val original = AppConfig(
            global = GlobalSettings(adminPasswordHash = PasswordHasher.hash("x"), hideExit = true),
            resources = mapOf(
                "fix.css" to Resource("body{}".toByteArray(), isText = true),
                "beep.ogg" to Resource(byteArrayOf(0, 1, -1, 42), isText = false),
            ),
            profiles = listOf(
                Profile(id = "a", name = "A", startUrl = "https://a.test", allowList = listOf("a.test"), userAgent = "UA {default}"),
                Profile(
                    id = "b",
                    name = "B",
                    startUrl = "http://10.0.0.1",
                    kiosk = KioskSettings(immersive = true),
                    viewport = ViewportSettings(mode = ViewportMode.FIXED, width = 320, initialScale = 150, pinchZoom = false),
                    keyboard = KeyboardSettings(
                        soft = SoftKeyboard.NONE,
                        showOnFocus = false,
                        backKey = "{F3}",
                        remap = listOf(KeyRemap("BUTTON_L1", "{TAB}"), KeyRemap("F7", "")),
                        hotkeys = mapOf("toggleKeyboard" to "F12"),
                        longPressDigitsAsF = true,
                    ),
                    injections = listOf(
                        Injection(urlMatch = "/sap/", matchType = MatchType.CONTAINS, css = "res:fix.css"),
                        Injection(timing = InjectionTiming.PAGE_LOADED, html = "<b>x</b>", htmlPosition = HtmlPosition.HEAD, sourceContains = "form"),
                    ),
                    errorPages = ErrorPageSettings(template = "<p>{{message}}</p>", showHttpErrors = true),
                    sounds = SoundSettings(scanOk = "res:beep.ogg", error = "tone:1400:200"),
                ),
            ),
        )
        assertEquals(original, ConfigJson.parse(ConfigJson.write(original)))
    }

    @Test
    fun `parses branding and profile colors`() {
        val config = ConfigJson.parse(
            """
            {
              "resources": { "logo.png": { "base64": "iVBORw0KGgo=" } },
              "global": { "branding": { "title": "Warehouse North", "subtitle": "Hall 3", "color": "#00796b", "logo": "res:logo.png" } },
              "profiles": [{ "startUrl": "https://x.test", "color": "#f57c00" }]
            }
            """,
        )
        assertEquals(Branding("Warehouse North", "Hall 3", "#00796B", "res:logo.png"), config.global.branding)
        assertEquals("#F57C00", config.profiles.single().color)
        assertEquals(config, ConfigJson.parse(ConfigJson.write(config)))
    }

    @Test
    fun `version 1 zoom fields map into viewport`() {
        val profile = ConfigJson.parse("""{"version":1,"profiles":[{"startUrl":"https://x.test","textZoom":150,"pinchZoom":false}]}""")
            .profiles.single()
        assertEquals(150, profile.viewport.textZoom)
        assertFalse(profile.viewport.pinchZoom)
        assertEquals(ViewportMode.PAGE, profile.viewport.mode)
    }

    @Test
    fun `parses keyboard injections and resources`() {
        val config = ConfigJson.parse(
            """
            {
              "resources": { "sap.css": { "text": "input{font-size:20px}" } },
              "profiles": [{
                "startUrl": "https://sap.test",
                "keyboard": { "soft": "system", "showOnFocus": false, "remap": [{ "key": "F5", "send": "{NAVIGATE-REFRESH}" }],
                              "hotkeys": { "toggleKeyboard": "F12", "menu": null } },
                "injections": [{ "match": { "url": "^https://sap\\.test/a", "type": "regex" }, "css": "res:sap.css" }]
              }]
            }
            """,
        )
        val profile = config.profiles.single()
        assertEquals(mapOf("toggleKeyboard" to "F12"), profile.keyboard.hotkeys)
        assertEquals(KeyRemap("F5", "{NAVIGATE-REFRESH}"), profile.keyboard.remap.single())
        assertEquals(MatchType.REGEX, profile.injections.single().matchType)
        assertEquals(InjectionTiming.DOCUMENT_START, profile.injections.single().timing)
        assertEquals("input{font-size:20px}", config.content(profile.injections.single().css))
    }

    @Test
    fun `derives missing ids from names`() {
        val config = ConfigJson.parse("""{"profiles":[{"name":"Goods Receipt Hall 2","startUrl":"https://x.test"}]}""")
        assertEquals("goods-receipt-hall-2", config.profiles.single().id)
    }

    @Test
    fun `rejects invalid input`() {
        assertRejected("""not json""")
        assertRejected("""{"profiles":[{"name":"x"}]}""")
        assertRejected("""{"profiles":[{"startUrl":"ftp://x"}]}""")
        assertRejected("""{"profiles":[{"id":"a","startUrl":"https://x"},{"id":"a","startUrl":"https://y"}]}""")
        assertRejected("""{"version":99}""")
        assertRejected("""{"global":{"adminPasswordHash":"plain"}}""")
        assertRejected("""{"profiles":[{"startUrl":"https://x","viewport":{"mode":"fixed"}}]}""")
        assertRejected("""{"profiles":[{"startUrl":"https://x","injections":[{"css":"res:missing.css"}]}]}""")
        assertRejected("""{"profiles":[{"startUrl":"https://x","injections":[{"match":{"url":"(","type":"regex"},"css":"x"}]}]}""")
        assertRejected("""{"profiles":[{"startUrl":"https://x","injections":[{"match":{"url":"/a"}}]}]}""")
        assertRejected("""{"profiles":[{"startUrl":"https://x","keyboard":{"hotkeys":{"fly":"F1"}}}]}""")
        assertRejected("""{"resources":{"../evil":{"text":"x"}}}""")
        assertRejected("""{"global":{"branding":{"color":"blue"}}}""")
        assertRejected("""{"global":{"branding":{"logo":"res:missing.png"}}}""")
        assertRejected("""{"global":{"branding":{"logo":"https://x.test/logo.png"}}}""")
        assertRejected("""{"profiles":[{"startUrl":"https://x","color":"#12345"}]}""")
        assertRejected("""{"resources":{"a.bin":{"base64":"!!!"}}}""")
    }

    @Test
    fun `an allow list written as text is read as hosts separated by commas`() {
        fun list(value: String) = ConfigJson.parse("""{"profiles":[{"startUrl":"https://x.test","allowList":$value}]}""").profiles.single().allowList
        assertEquals(listOf("wms.example.com"), list(""""wms.example.com""""))
        assertEquals(listOf("wms.example.com", "sso.example.org"), list("""" wms.example.com, sso.example.org,""""))
        assertEquals(emptyList<String>(), list("null"))
    }

    @Test
    fun `lists of another type are refused with their path instead of counting as empty`() {
        // An empty allow list opens the browser for every host.
        assertRejected("""{"profiles":[{"startUrl":"https://x","allowList":5}]}""", "profiles[0].allowList must be an array of host names")
        assertRejected("""{"profiles":[{"startUrl":"https://x","allowList":{"host":"a"}}]}""", "profiles[0].allowList must be an array")
        assertRejected("""{"profiles":[{"startUrl":"https://x","allowList":["a.example",{"host":"b"}]}]}""", "profiles[0].allowList[1]")
        assertRejected("""{"profiles":[{"startUrl":"https://x","allowList":["a.example",null]}]}""", "profiles[0].allowList[1]")
        assertRejected("""{"profiles":{"startUrl":"https://x"}}""", "profiles must be an array")
        assertRejected("""{"profiles":[{"startUrl":"https://x","injections":{"css":"x"}}]}""", "profiles[0].injections must be an array")
    }

    @Test
    fun `injection expressions JavaScript does not know are refused with their path`() {
        fun config(url: String) = """{"profiles":[{"startUrl":"https://x","injections":[{"match":{"url":"$url","type":"regex"},"css":"x"}]}]}"""
        assertEquals("(?i)/pick/", ConfigJson.parse(config("(?i)/pick/")).profiles.single().injections.single().urlMatch)
        assertRejected(config("""\\Q/pick/\\E"""), "profiles[0].injections[0].match.url: \\Q ")
        assertRejected(config("/pick/a++"), "profiles[0].injections[0].match.url")
        assertRejected(config("(?s)/pick/"), "profiles[0].injections[0].match.url")
    }

    @Test
    fun `finds plain passwords, also in a text that cannot be read`() {
        fun found(text: String) = ConfigJson.passwordsIn(text).let { listOf(it.admin, it.exit) }
        assertEquals(listOf(true, false), found("""{"global":{"adminPassword":"x"}}"""))
        assertEquals(listOf(false, true), found("""{"global":{"exitPassword":"x","adminPasswordHash":"y"}}"""))
        assertEquals(listOf(false, false), found("""{"global":{"adminPasswordHash":"x","adminPassword":""}}"""))
        assertEquals(listOf(true, true), found("""{"adminpassword":"x","Global":{"ExitPassword":"y"}}"""))
        // No JSON: the name of the field is enough, but not the one of the hash.
        assertEquals(listOf(true, false), found("""{"global":{"adminPassword":"x"}, broken"""))
        assertEquals(listOf(true, false), found("adminPassword=x"))
        assertEquals(listOf(false, false), found("""{"global":{"adminPasswordHash":"x"}, broken"""))
        // The word in a script is no password.
        assertEquals(listOf(false, false), found("""{"resources":{"a.js":{"text":"var adminPassword = ask();"}}}"""))
    }

    @Test
    fun `language follows the device unless configured`() {
        assertEquals(Languages.AUTO, ConfigJson.parse("{}").global.language)
        val chinese = ConfigJson.parse("""{"global":{"language":"zh-hans"}}""")
        assertEquals("zh-Hans", chinese.global.language)
        assertEquals("zh-Hans", ConfigJson.parse(ConfigJson.write(chinese)).global.language)
        assertRejected("""{"global":{"language":"tlh"}}""")
    }

    @Test
    fun `password hashes verify only the right password`() {
        val hash = PasswordHasher.hash("correct")
        assertTrue(PasswordHasher.verify("correct", hash))
        assertFalse(PasswordHasher.verify("wrong", hash))
        assertFalse(PasswordHasher.verify("correct", null))
        assertFalse(PasswordHasher.verify("correct", "pbkdf2-sha256\$x\$y\$z"))
    }

    private fun assertRejected(json: String, message: String = "") {
        try {
            ConfigJson.parse(json)
        } catch (e: ConfigException) {
            assertTrue("${e.message} should contain $message", e.message!!.contains(message))
            return
        }
        fail("Expected rejection of $json")
    }
}
