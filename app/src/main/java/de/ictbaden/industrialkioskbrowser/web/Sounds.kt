package de.ictbaden.industrialkioskbrowser.web

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.util.Log
import de.ictbaden.industrialkioskbrowser.config.AppConfig
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.sin

/**
 * Plays sound specs: `none`, `beep`, `error`, `tone:<hz>:<ms>[:<hz>:<ms>…]` or `res:<name>`
 * (an audio file from the configuration's resources).
 */
class Sounds(private val context: Context, private val config: AppConfig) {

    /** Kept until they are through; a player nobody refers to can be collected in the middle of its sound. */
    private val playing = mutableSetOf<MediaPlayer>()

    fun play(spec: String) {
        val value = spec.trim()
        when {
            value.isEmpty() || value == "none" -> Unit
            value == "beep" -> tones(listOf(1000 to 100))
            value == "error" -> tones(listOf(1400 to 200, 1000 to 200))
            value.startsWith("tone:") -> parseTones(value.removePrefix("tone:"))?.let(::tones)
                ?: Log.w(TAG, "Invalid tone spec \"$value\"")
            value.startsWith(AppConfig.RES_PREFIX) -> playResource(value.removePrefix(AppConfig.RES_PREFIX))
            else -> Log.w(TAG, "Unknown sound \"$value\"")
        }
    }

    private fun tones(tones: List<Pair<Int, Int>>) = thread(name = "tone") {
        val samples = tones.flatMap { (hz, ms) -> sine(hz, ms).asIterable() + ShortArray(SAMPLE_RATE * 30 / 1000).asIterable() }
            .toShortArray()
        // Creating the track can fail too (audio policy, no free tracks): never let a tone crash the app.
        var track: AudioTrack? = null
        try {
            val minBuffer = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(maxOf(minBuffer, 4096))
                .build()
            track.play()
            track.write(samples, 0, samples.size) // blocks until the samples are queued
            Thread.sleep(minBuffer * 1000L / (SAMPLE_RATE * 2) + 50) // let the tail play out
            track.stop()
        } catch (e: Exception) {
            Log.w(TAG, "Tone playback failed", e)
        } finally {
            track?.release()
        }
    }

    private fun playResource(name: String) {
        val resource = config.resources[name] ?: run {
            Log.w(TAG, "Unknown sound resource \"$name\"")
            return
        }
        // A file the device cannot play must not crash the app: the sound comes with every scan.
        val player = MediaPlayer()
        try {
            player.setOnPreparedListener { it.start() }
            player.setOnCompletionListener(::release)
            player.setOnErrorListener { failed, what, extra ->
                Log.w(TAG, "Sound \"$name\" cannot be played ($what, $extra)")
                release(failed)
                true
            }
            playing += player
            player.setDataSource(cached(resource.bytes).path)
            player.prepareAsync()
        } catch (e: Exception) {
            Log.w(TAG, "Sound \"$name\" cannot be played", e)
            release(player)
        }
    }

    private fun release(player: MediaPlayer) {
        playing -= player
        player.release()
    }

    /**
     * The sound as a file, named after its content: another sound of the same length under the same name is another
     * file. Written aside first, so that an interrupted write leaves no half file that would be used from then on.
     */
    private fun cached(bytes: ByteArray): File {
        val file = File(context.cacheDir, fileName(bytes))
        if (file.exists()) return file
        val tmp = File(context.cacheDir, "${file.name}.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(file)) throw IOException("${file.name} cannot be written")
        return file
    }

    private fun sine(hz: Int, ms: Int): ShortArray {
        val count = SAMPLE_RATE * ms / 1000
        return ShortArray(count) { i -> (sin(2 * PI * i * hz / SAMPLE_RATE) * Short.MAX_VALUE * 0.6).toInt().toShort() }
    }

    companion object {
        private const val TAG = "Sounds"
        private const val SAMPLE_RATE = 22_050

        /** Whether [play] knows what [spec] means; a `res:` sound still needs its resource. */
        fun isKnown(spec: String): Boolean {
            val value = spec.trim()
            return value in listOf("none", "beep", "error") ||
                value.startsWith(AppConfig.RES_PREFIX) ||
                (value.startsWith("tone:") && parseTones(value.removePrefix("tone:")) != null)
        }

        internal fun fileName(bytes: ByteArray): String =
            "sound-" + MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        fun parseTones(spec: String): List<Pair<Int, Int>>? {
            val numbers = spec.split(':').map { it.trim().toIntOrNull() ?: return null }
            if (numbers.isEmpty() || numbers.size % 2 != 0) return null
            return numbers.chunked(2).map { (hz, ms) -> hz.coerceIn(100, 8000) to ms.coerceIn(10, 2000) }
        }
    }
}
