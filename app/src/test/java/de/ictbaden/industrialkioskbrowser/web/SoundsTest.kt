package de.ictbaden.industrialkioskbrowser.web

import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.os.Looper
import android.view.ViewGroup
import android.webkit.WebView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ictbaden.industrialkioskbrowser.R
import de.ictbaden.industrialkioskbrowser.config.AppConfig
import de.ictbaden.industrialkioskbrowser.config.ConfigStore
import de.ictbaden.industrialkioskbrowser.config.Profile
import de.ictbaden.industrialkioskbrowser.config.Resource
import de.ictbaden.industrialkioskbrowser.config.ScanQueueSettings
import de.ictbaden.industrialkioskbrowser.config.ScannerSettings
import de.ictbaden.industrialkioskbrowser.config.SoundSettings
import de.ictbaden.industrialkioskbrowser.scanner.ScanResult
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.util.DataSource
import java.io.File
import java.io.IOException
import java.time.Duration

/** Sounds from the resources of the configuration (`res:<name>`). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class SoundsTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val files get() = context.cacheDir.listFiles().orEmpty().filter { it.name.startsWith("sound-") }
    private val players = mutableListOf<ShadowMediaPlayer>()

    @Before
    fun setUp() {
        ConfigStore.reset()
        File(context.filesDir, "config.json").delete()
        files.forEach { it.delete() }
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(300, 10) }
        ShadowMediaPlayer.setCreateListener { _: MediaPlayer, shadow: ShadowMediaPlayer -> players += shadow }
    }

    @Test
    fun `a file the device cannot play does not stop the scan`() {
        val bytes = byteArrayOf(1, 2, 3)
        val file = File(context.cacheDir, Sounds.fileName(bytes))
        ShadowMediaPlayer.addException(DataSource.toDataSource(file.path), IOException("Prepare failed.: status=0x1"))
        val profile = Profile(
            "wms", "WMS", "https://wms.example.com/app",
            sounds = SoundSettings(scanOk = "res:beep.wav"),
            scanner = ScannerSettings(queue = ScanQueueSettings(enabled = false)),
        )
        ConfigStore.get(context).update { AppConfig(profiles = listOf(profile), resources = mapOf("beep.wav" to Resource(bytes, isText = false))) }
        val intent = Intent(context, BrowserActivity::class.java).putExtra(BrowserActivity.EXTRA_PROFILE_ID, "wms")
        val activity = Robolectric.buildActivity(BrowserActivity::class.java, intent).setup().get()
        val webView = activity.findViewById<ViewGroup>(R.id.webContainer).getChildAt(0) as WebView
        repeat(2) { activity.onScan(ScanResult("4711", "CODE128", "test", 0)) }
        assertTrue(shadowOf(webView).lastEvaluatedJavascript.contains("\"data\":\"4711\""))
        assertEquals(2, players.size)
        assertTrue(players.all { it.state == ShadowMediaPlayer.State.END })
    }

    @Test
    fun `an error while playing releases the player`() {
        sounds(1, 2, 3).play("res:beep.wav")
        players.single().invokeErrorListener(MediaPlayer.MEDIA_ERROR_UNKNOWN, 0)
        assertEquals(ShadowMediaPlayer.State.END, players.single().state)
    }

    @Test
    fun `another sound of the same length is played instead of the old one`() {
        sounds(1, 2, 3).play("res:beep.wav")
        sounds(4, 5, 6).play("res:beep.wav")
        assertEquals(2, files.size)
        val played = files.single { DataSource.toDataSource(it.path) == players.last().dataSource }
        assertArrayEquals(byteArrayOf(4, 5, 6), played.readBytes())
        // Once written, a file is used again.
        sounds(4, 5, 6).play("res:beep.wav")
        assertEquals(2, files.size)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        assertTrue(players.all { it.isReallyPlaying })
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        assertTrue(players.all { it.state == ShadowMediaPlayer.State.END })
    }

    private fun sounds(vararg content: Byte) =
        Sounds(context, AppConfig(resources = mapOf("beep.wav" to Resource(content, isText = false))))
}
