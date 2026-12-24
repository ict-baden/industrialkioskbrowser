package de.ictbaden.industrialkioskbrowser.config

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/** Every configuration in `examples/` (and the test profiles in `tools/`) must be accepted by the app as-is, without a warning. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ExamplesTest {

    private val examples = listOf("../examples", "../tools/scan-queue")
        .flatMap { dir -> File(dir).listFiles { file -> file.extension == "json" }.orEmpty().sortedBy { it.name } }

    @Test
    fun `all example configurations are valid`() {
        assertTrue("no examples found in ${File("../examples").absolutePath}", examples.isNotEmpty())
        for (file in examples) {
            val parsed = try {
                ConfigJson.parseWithWarnings(file.readText())
            } catch (e: ConfigException) {
                throw AssertionError("${file.name}: ${e.message}", e)
            }
            assertEquals(file.name, emptyList<String>(), parsed.warnings)
            val config = parsed.config
            assertTrue("${file.name} has no profiles", config.profiles.isNotEmpty())
            // Exported form must parse back to the same configuration.
            assertEquals(file.name, config, ConfigJson.parse(ConfigJson.write(config)))
        }
    }
}
