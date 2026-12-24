package de.ictbaden.industrialkioskbrowser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Statements in the documentation that have to match the app and the workflows. */
class DocsTest {

    private val root = File("..")
    private val docs = File(root, "docs").listFiles { file -> file.extension == "md" }.orEmpty().toList()

    /** Text with single spaces, so that a line break inside a sentence does not matter. */
    private fun text(file: File) = file.readText().replace(Regex("\\s+"), " ")

    /** Merging a pull request reaches every device from Google Play: said where people look before they merge. */
    @Test
    fun `the automatic release and how to avoid it are documented`() {
        val workflow = File(root, ".github/workflows/auto-release.yml").readText()
        for (word in listOf("[kein Release]", "kein-release")) assertTrue("auto-release.yml: $word", workflow.contains(word))
        for (name in listOf("CONTRIBUTING.md", "docs/play-store.md")) {
            val text = text(File(root, name))
            for (word in listOf("auto-release.yml", "[kein Release]", "kein-release")) assertTrue("$name: $word", text.contains(word))
        }
    }

    @Test
    fun `every key of the managed configuration is documented`() {
        val schema = File("src/main/res/xml/app_restrictions.xml").readText()
        val keys = Regex("android:key=\"([^\"]+)\"").findAll(schema).map { it.groupValues[1] }.toList()
        assertTrue("no keys found", keys.size >= 6)
        val table = File(root, "docs/deployment.md").readLines().filter { it.startsWith("| `") }
        for (key in keys) assertTrue("docs/deployment.md: $key", table.any { it.startsWith("| `$key` |") })
    }

    /** Own templates are written from the documentation, and the picture of the error page is made by the script. */
    @Test
    fun `every placeholder of the error page is documented and known to the screenshots`() {
        val placeholders = Regex("\\{\\{(\\w+)}}").findAll(File("src/main/assets/status.html").readText()).map { it.groupValues[1] }.toSet()
        assertTrue("$placeholders", placeholders.containsAll(listOf("title", "message", "auto")))
        val configuration = File(root, "docs/configuration.md").readText()
        val screenshots = File(root, "tools/screenshots/stage_web.py").readText()
        for (name in placeholders) {
            assertTrue("docs/configuration.md: $name", configuration.contains("`{{$name}}`"))
            assertTrue("stage_web.py: $name", screenshots.contains("\"$name\": "))
        }
    }

    /** Whoever reads that a release needs a reinstall sends people to devices for nothing. */
    @Test
    fun `releases are described with the release key of the workflow`() {
        val key = Regex("RELEASE_CERT_SHA256: ([0-9a-f]{64})").find(File(root, ".github/workflows/build.yml").readText())!!.groupValues[1]
        assertTrue("docs/deployment.md: fingerprint", File(root, "docs/deployment.md").readText().contains(key))
        for (name in listOf("README.md", "docs/deployment.md", "docs/limitations.md")) {
            assertFalse(name, text(File(root, name)).contains("debug-signed", ignoreCase = true))
        }
    }

    /** `Industrial Kiosk Browser.beep()` is what a search and replace of the product name leaves behind. */
    @Test
    fun `JavaScript examples use names the bridge has`() {
        val bridge = File("src/main/assets/js/bridge.js").readText()
        val names = Regex("(\\w+): (?:function|Object)").findAll(bridge).map { it.groupValues[1] }.toSet()
        assertTrue("$names", names.containsAll(listOf("beep", "scanner", "busy")))
        val blocks = (docs + File(root, "README.md")).flatMap { file ->
            Regex("```js\n(.*?)```", RegexOption.DOT_MATCHES_ALL).findAll(file.readText()).map { file.name to it.groupValues[1] }
        }
        assertTrue("no examples found", blocks.size >= 5)
        for ((name, code) in blocks) {
            assertFalse("$name: $code", code.contains("Industrial Kiosk Browser."))
            for (call in Regex("IndustrialKioskBrowser\\.(?:scanner\\.)?(\\w+)").findAll(code)) {
                assertTrue("$name: ${call.value}", call.groupValues[1] in names)
            }
        }
    }

    @Test
    fun `every field of the scanner status is documented`() {
        val handler = File("src/main/java/de/ictbaden/industrialkioskbrowser/web/BridgeHandler.kt").readText()
        val fields = Regex("\\.put\\(\"(\\w+)\"").findAll(handler.substringAfter("\"scanner.status\"").substringBefore("\"scanner.busy\"")).map { it.groupValues[1] }.toList()
        assertTrue("$fields", fields.containsAll(listOf("name", "ready")))
        val example = File(root, "docs/web-integration.md").readText().substringBefore("IndustrialKioskBrowser.scanner.status()").substringAfterLast("const {")
        for (field in fields) assertTrue("docs/web-integration.md: $field", Regex("\\b$field\\b").containsMatchIn(example))
    }

    /** "What is stored on the device" has to be complete. */
    @Test
    fun `every preferences file of the app is documented`() {
        val names = File("src/main/java").walk().filter { it.extension == "kt" }
            .flatMap { Regex("PREFS = \"(\\w+)\"").findAll(it.readText()) }.map { it.groupValues[1] }.toSet()
        assertTrue("$names", names.size >= 2)
        val privacy = File(root, "docs/data-and-privacy.md").readText()
        for (name in names) assertTrue("docs/data-and-privacy.md: $name", privacy.contains("shared_prefs/$name.xml"))
    }

    @Test
    fun `no outdated versions and states, no table torn apart by an empty line`() {
        for (file in docs + File(root, "README.md")) {
            val text = text(file)
            for (old in listOf("0.7.1", "first review pending")) assertFalse("${file.name}: $old", text.contains(old))
            val lines = file.readLines()
            for (i in 1 until lines.size) {
                if (!lines[i].startsWith("|") || lines[i - 1].startsWith("|")) continue
                assertTrue("${file.name}:${i + 1} is no head of a table", lines.getOrNull(i + 1).orEmpty().matches(Regex("\\|[-:| ]+\\|")))
            }
        }
    }

    /** What the documents said up to 1.0.1; [NetworkManifestTest] checks that it no longer applies. */
    @Test
    fun `no document says that ML Kit sends usage statistics`() {
        assertTrue("no documents found", docs.size >= 10)
        for (file in docs + File(root, "README.md") + File(root, "THIRD-PARTY-NOTICES.txt")) {
            val text = text(file)
            for (old in listOf("send anonymous usage", "cannot switch this off", "what ML Kit sends to")) {
                assertFalse("${file.name}: $old", text.contains(old, ignoreCase = true))
            }
        }
    }
}
