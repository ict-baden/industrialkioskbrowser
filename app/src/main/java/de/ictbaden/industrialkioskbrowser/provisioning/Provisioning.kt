package de.ictbaden.industrialkioskbrowser.provisioning

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.RestrictionsManager
import android.os.Build
import android.os.Bundle
import android.os.UserManager
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.content.edit
import de.ictbaden.industrialkioskbrowser.BuildConfig
import de.ictbaden.industrialkioskbrowser.config.ConfigCheck
import de.ictbaden.industrialkioskbrowser.config.ConfigException
import de.ictbaden.industrialkioskbrowser.config.ConfigJson
import de.ictbaden.industrialkioskbrowser.config.ConfigStore
import de.ictbaden.industrialkioskbrowser.config.KioskSettings
import de.ictbaden.industrialkioskbrowser.config.PasswordHasher
import de.ictbaden.industrialkioskbrowser.config.Profile
import java.io.File

/**
 * Applies configuration pushed by an EMM: Android managed configurations
 * (`res/xml/app_restrictions.xml`) and config files dropped into the app's external files
 * directory or Zebra's persistent `/enterprise/usr`. Each source is applied once per change – and once
 * more by a newer version of the app when this one did not understand all of it ([isDue]).
 *
 * The managed configuration can only be written by the EMM and is trusted. Both folders are not:
 * the app folder (`Android/data/<package>/files/`) is writable by adb and, up to Android 10, by any
 * app with storage permission; `/enterprise/usr` is world-writable on Zebra devices (`drwxrwxrwx`,
 * checked on Android 15), so every app can put a file there. A file from either folder is checked
 * like a broadcast ([fileRefusal]).
 */
object Provisioning {
    const val CONFIG_FILE_NAME = "industrialkioskbrowser.json"
    const val MANAGED_PROFILE_ID = "managed"
    private const val TAG = "Provisioning"
    private const val PREFS = "provisioning"
    private const val KEY_LAST_ERROR = "last_error"
    private const val KEY_LAST_WARNINGS = "last_warnings"
    private const val KEY_MANAGED = "managed"
    private const val KEY_FILE_PREFIX = "file:"
    private const val KEY_INCOMPLETE_PREFIX = "incomplete:"

    /** Configuration files have no change broadcast: screens in front look at them this often. */
    const val FILE_CHECK_INTERVAL_MS = 5_000L

    /** Set when a source outside the app changed the configuration, until [takeArrived]. Main thread only. */
    private var arrived = false

    /** A file that is no JSON and was written to this recently may not be complete yet. */
    private const val UNFINISHED_MS = 30_000L

    /** Longer than any host name that somebody mistyped. */
    private const val MAX_SHOWN_ENTRY = 60

    /** Keys of `res/xml/app_restrictions.xml`, and the marker Android sets while the EMM has not sent any yet. */
    @VisibleForTesting
    internal val MANAGED_KEYS =
        setOf("config_json", "start_url", "allow_list", "profile_name", "kiosk_mode", "admin_password", UserManager.KEY_RESTRICTIONS_PENDING)

    /** [versionCode] is only passed by tests. */
    fun applyAll(context: Context, versionCode: Int = BuildConfig.VERSION_CODE) {
        val recovered = ConfigStore.get(context).recovered
        if (recovered == ConfigStore.Recovery.DEFAULTS) forgetApplied(context)
        applyManagedConfig(context, versionCode)
        applyFiles(context, versionCode)
        if (recovered != null) reportRecovery(context, recovered)
    }

    /** Only the configuration files; an unchanged file costs a `stat`, so an open session checks them regularly. */
    fun applyFiles(context: Context, versionCode: Int = BuildConfig.VERSION_CODE) {
        appFolderFile(context)?.let { applyConfigFile(context, it, enterprise = false, versionCode) }
        applyConfigFile(context, enterpriseFile, enterprise = true, versionCode)
    }

    /** The stored configuration is lost: every source counts as new again. */
    private fun forgetApplied(context: Context) = prefs(context).edit {
        prefs(context).all.keys
            .filter { it == KEY_MANAGED || it.startsWith(KEY_FILE_PREFIX) || it.startsWith(KEY_INCOMPLETE_PREFIX) || it == KEY_LAST_ERROR }
            .forEach(::remove)
    }

    private fun reportRecovery(context: Context, recovered: ConfigStore.Recovery) {
        // Most likely the storage is full. The app runs with what it has; the loss stays open, so this comes again.
        runCatching { ConfigStore.get(context).recoveryHandled() }.onFailure { Log.e(TAG, "Cannot save the configuration after its loss", it) }
        val message = when (recovered) {
            ConfigStore.Recovery.BACKUP -> "Stored configuration was unreadable, its backup is used"
            ConfigStore.Recovery.DEFAULTS -> "Stored configuration was unreadable and is lost; managed configuration and configuration files were applied again"
        }
        val error = lastError(context)
        if (error?.contains(message) == true) return
        // An error of the sources that were just applied is the more important part.
        prefs(context).edit { putString(KEY_LAST_ERROR, listOfNotNull(error, message).joinToString("\n")) }
    }

    fun appFolderFile(context: Context): File? = context.getExternalFilesDir(null)?.let { File(it, CONFIG_FILE_NAME) }

    @VisibleForTesting
    internal var enterpriseFile = File("/enterprise/usr", CONFIG_FILE_NAME)

    /**
     * Why a file from the app folder is refused, or `null` when it may be applied: once an admin
     * password is set the file has to contain it as `global.adminPassword` (plain text). Without a
     * password it is accepted on managed devices and from Android 11 on, where only adb (USB, i.e.
     * physical access) can write into the app folder.
     */
    @VisibleForTesting
    internal fun appFolderRefusal(context: Context, text: String, sdk: Int = Build.VERSION.SDK_INT): String? =
        fileRefusal(context, text, enterprise = false, sdk = sdk)

    /**
     * The same check for both folders. `/enterprise/usr` differs in one point: without an admin
     * password its file is always accepted. That is the first provisioning with StageNow, where
     * nothing is protected yet; the file should set the admin password, and from then on every
     * file has to prove that it knows it.
     */
    @VisibleForTesting
    internal fun fileRefusal(context: Context, text: String, enterprise: Boolean, sdk: Int = Build.VERSION.SDK_INT): String? {
        val adminHash = ConfigStore.get(context).config.global.adminPasswordHash
            ?: return if (enterprise || sdk >= Build.VERSION_CODES.R || isManaged(context)) null
            else "Refused: no admin password set, and before Android 11 other apps can write this file. Set an admin password and add it to the file as global.adminPassword, or use /enterprise/usr or the managed configuration."
        return AdminGate.message(AdminGate.check(context, AdminGate.Source.FILE, ConfigJson.plainAdminPassword(text), adminHash))
    }

    /**
     * True when an EMM manages this app: it has a managed configuration, or the device or work
     * profile has an owner (Android Enterprise). Only then may other apps configure it without the
     * admin password, see [ConfigReceiver].
     */
    fun isManaged(context: Context): Boolean {
        val restrictions = context.getSystemService(RestrictionsManager::class.java)?.applicationRestrictions
        if (restrictions != null && !restrictions.isEmpty) return true
        val dpm = context.getSystemService(DevicePolicyManager::class.java) ?: return false
        return dpm.activeAdmins.orEmpty().any { dpm.isDeviceOwnerApp(it.packageName) || dpm.isProfileOwnerApp(it.packageName) }
    }

    /** Shown in the settings: StageNow and EMM scripts usually do not show broadcast results. `null` clears it. */
    fun reportError(context: Context, source: String, message: String?) = prefs(context).edit {
        if (message == null) remove(KEY_LAST_ERROR) else putString(KEY_LAST_ERROR, "$source: $message")
    }

    fun lastError(context: Context): String? = prefs(context).getString(KEY_LAST_ERROR, null)

    /** What the app did not understand in the configuration applied last ([ConfigJson.Parsed]); shown in the settings. */
    fun reportWarnings(context: Context, source: String, warnings: List<String>) = prefs(context).edit {
        if (warnings.isEmpty()) remove(KEY_LAST_WARNINGS) else putString(KEY_LAST_WARNINGS, "$source:\n${warnings.joinToString("\n")}")
    }

    fun lastWarnings(context: Context): String? = prefs(context).getString(KEY_LAST_WARNINGS, null)

    /**
     * A source is applied when it changed. An unchanged one is applied again after an update of the app if the
     * version that applied it refused it as invalid or did not know a field or value – otherwise a new setting
     * would only work once the administrator changes something else, too. Anything else stays as it is, because
     * the settings may have been changed on the device since.
     */
    private fun isDue(context: Context, key: String, fingerprint: String, versionCode: Int): Boolean {
        val prefs = prefs(context)
        if (fingerprint != prefs.getString(key, null)) return true
        val incompleteIn = prefs.getInt(KEY_INCOMPLETE_PREFIX + key, versionCode)
        return incompleteIn != versionCode
    }

    /** [incompleteIn]: the version of the app that did not understand all of it, `null` when it did. */
    private fun remember(context: Context, key: String, fingerprint: String, incompleteIn: Int?) = prefs(context).edit {
        putString(key, fingerprint)
        if (incompleteIn == null) remove(KEY_INCOMPLETE_PREFIX + key) else putInt(KEY_INCOMPLETE_PREFIX + key, incompleteIn)
    }

    private fun applyManagedConfig(context: Context, versionCode: Int) {
        val restrictions = context.getSystemService(RestrictionsManager::class.java)?.applicationRestrictions ?: return
        val fingerprint = fingerprint(restrictions)
        if (!isDue(context, KEY_MANAGED, fingerprint, versionCode)) return
        var incomplete = restrictions.keySet().any { it !in MANAGED_KEYS }
        val error = runSource(context, "Managed Configuration") {
            val store = ConfigStore.get(context)
            val configJson = restrictions.getString("config_json")?.trim()
            val startUrl = restrictions.getString("start_url")?.trim()
            when {
                !configJson.isNullOrEmpty() -> {
                    val known = !incomplete
                    incomplete = true // unless it can be read
                    val parsed = ConfigJson.parseWithWarnings(configJson)
                    incomplete = !known || parsed.unknown
                    store.import(parsed.config)
                    reportWarnings(context, "Managed Configuration", parsed.warnings)
                }
                !startUrl.isNullOrEmpty() -> {
                    if (!startUrl.startsWith("http://") && !startUrl.startsWith("https://")) {
                        throw ConfigException("start_url must start with http:// or https://")
                    }
                    val kiosk = restrictions.getBoolean("kiosk_mode", false)
                    val profile = Profile(
                        id = MANAGED_PROFILE_ID,
                        name = restrictions.getString("profile_name")?.trim()?.ifEmpty { null } ?: "Managed",
                        startUrl = startUrl,
                        allowList = managedAllowList(restrictions),
                        launchOnStartup = true,
                        kiosk = KioskSettings(hideToolbar = kiosk, immersive = kiosk),
                    )
                    store.update { config -> config.upsert(profile).copy(global = config.global.copy(hideExit = kiosk)) }
                    // Those of a config_json that was there before.
                    reportWarnings(context, "Managed Configuration", emptyList())
                }
            }
            restrictions.getString("admin_password")?.takeIf { it.isNotEmpty() }?.let { password ->
                store.update { it.copy(global = it.global.copy(adminPasswordHash = PasswordHasher.hash(password))) }
            }
        }
        remember(context, KEY_MANAGED, fingerprint, if (incomplete || error != null) versionCode else null)
    }

    /**
     * `allow_list` of the simple mode: hosts separated by commas or line breaks, written like the entries of
     * `allowList`. An empty list opens the browser for every host, so whatever cannot be read is an error and
     * the profile stays as it was.
     */
    private fun managedAllowList(restrictions: Bundle): List<String> {
        @Suppress("DEPRECATION")
        val value = restrictions.get("allow_list") ?: return emptyList()
        if (value !is String) throw ConfigException("allow_list must be a text with hosts separated by commas")
        val entries = value.split(',', '\n', '\r').map(String::trim).filter(String::isNotEmpty)
        entries.firstOrNull { !ConfigCheck.isReadable(it) }?.let { throw ConfigException("allow_list: cannot read \"${it.take(MAX_SHOWN_ENTRY)}\"") }
        if (entries.isEmpty() && value.isNotBlank()) throw ConfigException("allow_list has no host in it")
        return entries
    }

    /**
     * A refused file is only tried again when it changes, so it cannot use up the password attempts.
     *
     * Other apps can read `/enterprise/usr` and, up to Android 10, the app folder. A file with a plain password
     * is therefore deleted once it was read – also a refused one, which nobody would look after any more.
     */
    private fun applyConfigFile(context: Context, file: File, enterprise: Boolean, versionCode: Int) {
        if (!file.canRead()) return
        val fingerprint = "${file.lastModified()}:${file.length()}"
        val key = KEY_FILE_PREFIX + file.path
        if (!isDue(context, key, fingerprint, versionCode)) return
        if (fingerprint == prefs(context).getString(key, null) && ConfigStore.get(context).config.global.adminPasswordHash != null) {
            // Only the app is newer. A file that is still there contains no plain admin password and would be
            // refused as if someone had tried to change the configuration.
            remember(context, key, fingerprint, incompleteIn = null)
            return
        }
        // While the gate is locked the file is not even checked; it is read again once the lock has expired.
        if (AdminGate.isLocked(context, AdminGate.Source.FILE)) {
            reportError(context, file.path, AdminGate.message(AdminGate.Result.LOCKED))
            return
        }
        var delete = false
        var unfinished = false
        var incomplete = false
        val error = runSource(context, file.path) {
            // Before reading: a huge file would end in OutOfMemoryError, which is no rejected configuration but a
            // crash – on every start, because the fingerprint is only stored below.
            if (file.length() > ConfigJson.MAX_LENGTH) throw ConfigJson.tooLarge()
            val text = file.readText()
            // Before anything can fail.
            val passwords = ConfigJson.passwordsIn(text)
            unfinished = !passwords.isJson && System.currentTimeMillis() - file.lastModified() in 0 until UNFINISHED_MS
            // A file with adminPasswordHash in /enterprise/usr is there to configure the app again after an
            // enterprise reset (docs/deployment.md): it stays, a plain exit password in it is only pointed out.
            val keep = enterprise && !passwords.admin && passwords.adminHash
            delete = passwords.admin || (passwords.exit && !keep)
            incomplete = true // unless it can be read
            val parsed = ConfigJson.parseWithWarnings(text)
            incomplete = parsed.unknown
            val imported = parsed.config
            val store = ConfigStore.get(context)
            fileRefusal(context, text, enterprise)?.let { throw ConfigException(it) }
            // A file never replaces an admin password that is already set.
            val adminHash = store.config.global.adminPasswordHash ?: imported.global.adminPasswordHash
            store.import(imported.copy(global = imported.global.copy(adminPasswordHash = adminHash)))
            val readable = if (passwords.exit && keep) listOf("global.exitPassword: other apps can read it in this file, use exitPasswordHash") else emptyList()
            reportWarnings(context, file.path, parsed.warnings + readable)
        }
        // Still being written: deleting it now would lose it. The next check looks at it again.
        if (unfinished) return
        val deleted = delete && file.delete()
        if (delete) Log.i(TAG, "${file.path} contained a password in plain text, deleted: $deleted")
        if (deleted && error != null) {
            reportError(context, file.path, "$error – the file was deleted, it contained a plain password")
            // It has to be sent again, perhaps unchanged (once the right password is set on the device).
            prefs(context).edit { remove(key).remove(KEY_INCOMPLETE_PREFIX + key) }
            return
        }
        remember(context, key, fingerprint, if (incomplete) versionCode else null)
    }

    /** The EMM, a file or a broadcast changed the configuration. Changes in the settings are not reported here. */
    fun markArrived() {
        arrived = true
    }

    /**
     * Whether a configuration has come from outside since the last call. The profile list then opens the startup
     * profile: on a new device the app is often started before its configuration is there.
     */
    fun takeArrived(): Boolean = arrived.also { arrived = false }

    /** Returns why [block] failed, `null` when it did not. */
    private fun runSource(context: Context, source: String, block: () -> Unit): String? {
        val before = ConfigStore.get(context).config
        return try {
            block()
            prefs(context).edit { remove(KEY_LAST_ERROR) }
            Log.i(TAG, "Applied configuration from $source")
            null
        } catch (e: Exception) {
            Log.e(TAG, "Configuration from $source rejected", e)
            reportError(context, source, e.message.orEmpty())
            e.message.orEmpty()
        } finally {
            if (ConfigStore.get(context).config != before) markArrived()
        }
    }

    private fun fingerprint(bundle: Bundle): String =
        bundle.keySet().sorted().joinToString("|") { key ->
            @Suppress("DEPRECATION")
            "$key=${bundle.get(key)}"
        }.hashCode().toString()

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
