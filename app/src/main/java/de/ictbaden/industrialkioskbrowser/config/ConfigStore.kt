package de.ictbaden.industrialkioskbrowser.config

import android.content.Context
import de.ictbaden.industrialkioskbrowser.R
import android.util.Log
import androidx.annotation.VisibleForTesting
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Process-wide holder of the persisted [AppConfig] (`files/config.json`).
 *
 * The file decides over the admin password and the kiosk lock, so a damaged one must not end in the open
 * demo profile: `config.json.bak` is a second copy of it. When neither can be read, [recovered]
 * tells [de.ictbaden.industrialkioskbrowser.provisioning.Provisioning] to apply its sources again.
 */
class ConfigStore private constructor(private val file: File, private val demoName: String) {

    /** What [load] had to fall back to. */
    enum class Recovery { BACKUP, DEFAULTS }

    private val backup = File(file.parentFile, "${file.name}.bak")

    /** The damaged file, kept for the search for the cause. Without a `config.json` next to it the loss was not dealt with yet. */
    private val broken = File(file.parentFile, "${file.name}.broken")

    /** Set when `config.json` could not be read, until [recoveryHandled]. */
    @Volatile
    var recovered: Recovery? = null
        private set

    @Volatile
    var config: AppConfig = load()
        private set

    private val listeners = CopyOnWriteArraySet<(AppConfig) -> Unit>()

    /**
     * [listener] is called after every saved change, on the thread that made it (settings, broadcast
     * receiver, provisioning) and while the store is still locked: hand the work over, don't update from it.
     */
    fun addListener(listener: (AppConfig) -> Unit) {
        listeners += listener
    }

    fun removeListener(listener: (AppConfig) -> Unit) {
        listeners -= listener
    }

    /**
     * Throws [ConfigException] and changes nothing when the result could not be read again: the next start
     * would fall back to the demo profile, without password and kiosk lock. [IOException] when it cannot be saved.
     */
    @Synchronized
    fun update(transform: (AppConfig) -> AppConfig): AppConfig {
        val updated = transform(config)
        val text = ConfigJson.write(updated)
        ConfigJson.parse(text, stored = true)
        replace(file, text)
        // Second, so that one of the two files is complete at any time.
        saveBackup { text }
        config = updated
        listeners.forEach { it(updated) }
        return updated
    }

    /** Replaces the configuration with [imported], keeping existing passwords the import does not set. */
    fun import(imported: AppConfig): AppConfig = update { current -> imported(imported, current) }

    /**
     * The sources were applied again; what is there now is the configuration, also for the next start. When it cannot be
     * saved ([update]), [recovered] stays as it is.
     */
    @Synchronized
    fun recoveryHandled() {
        if (!file.exists()) update { it }
        recovered = null
    }

    private fun load(): AppConfig {
        read(file)?.let {
            // Of 1.0.1 or older: a device that is set up may never change its configuration again.
            if (!backup.exists()) saveBackup(file::readText)
            return it
        }
        val damaged = file.exists()
        if (damaged) {
            runCatching { Files.move(file.toPath(), broken.toPath(), StandardCopyOption.REPLACE_EXISTING) }
                .onFailure { Log.w(TAG, "Could not set the damaged configuration aside", it) }
        }
        val saved = read(backup)
        if (saved != null) {
            Log.w(TAG, "Stored configuration is missing or invalid, using the backup")
            recovered = Recovery.BACKUP
            runCatching { replace(file, backup.readText()) }.onFailure { Log.w(TAG, "Could not restore the backup", it) }
            return saved
        }
        if (damaged || broken.exists() || backup.exists()) recovered = Recovery.DEFAULTS
        return AppConfig.initial(demoName)
    }

    /** `null` when [source] is missing or cannot be read. */
    private fun read(source: File): AppConfig? {
        if (!source.exists()) return null
        return try {
            ConfigJson.parse(source.readText(), stored = true)
        } catch (e: ConfigException) {
            Log.e(TAG, "${source.name} is invalid", e)
            null
        } catch (e: IOException) {
            Log.e(TAG, "${source.name} cannot be read", e)
            null
        }
    }

    private fun saveBackup(text: () -> String) {
        try {
            replace(backup, text())
        } catch (e: IOException) {
            Log.w(TAG, "No backup of the configuration", e)
        }
    }

    private fun replace(target: File, text: String) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(text.toByteArray())
            // Otherwise the new name can reach the disk before the content: an empty file after a power cut.
            out.fd.sync()
        }
        Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    companion object {
        private const val TAG = "ConfigStore"

        @Volatile
        private var instance: ConfigStore? = null

        /** [new] with the passwords of [current] it does not set itself. */
        fun imported(new: AppConfig, current: AppConfig): AppConfig = new.copy(
            global = new.global.copy(
                adminPasswordHash = new.global.adminPasswordHash ?: current.global.adminPasswordHash,
                exitPasswordHash = new.global.exitPasswordHash ?: current.global.exitPasswordHash,
            ),
        )

        fun get(context: Context): ConfigStore = instance ?: synchronized(this) {
            instance ?: ConfigStore(
                File(context.applicationContext.filesDir, "config.json"),
                context.getString(R.string.demo_profile_name),
            ).also { instance = it }
        }

        /** Forgets the cached store so the next [get] reads the file again (tests). */
        @VisibleForTesting
        internal fun reset() {
            instance = null
        }
    }
}
