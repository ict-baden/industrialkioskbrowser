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
