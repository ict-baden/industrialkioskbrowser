package de.ictbaden.industrialkioskbrowser.config

import de.ictbaden.industrialkioskbrowser.web.Macro
import de.ictbaden.industrialkioskbrowser.web.Sounds
import de.ictbaden.industrialkioskbrowser.web.UrlPolicy
import org.json.JSONArray
import org.json.JSONObject

/**
 * Points out what [ConfigJson] does not understand in a configuration: unknown fields, unknown values,
 * entries of the wrong type. Nothing in here rejects a configuration – a file written for a newer
 * version still has to work – but a typo like `allowlist` leaves a kiosk open for every host and must
 * not stay unnoticed.
 *
 * Warnings are English, they quote JSON field names. They name the place, never the value: a value
 * may be a password. **A new field in [ConfigJson] also needs its line in the tables below** (the
 * unit tests compare them with what [ConfigJson.write] produces).
 */
internal object ConfigCheck {

    /** Longer lists only repeat the same mistake; they are cut off with a count. */
    const val MAX_WARNINGS = 20
    private const val MAX_KEY_LENGTH = 40

    /** [unknown]: at least one field or value is unknown, so a newer version may understand more of it. */
    class Result(val warnings: List<String>, val unknown: Boolean)

    fun check(root: JSONObject): Result {
        val report = Report()
        ROOT.check(report, "", root)
        val more = report.warnings.size - MAX_WARNINGS
        val warnings = if (more > 0) report.warnings.take(MAX_WARNINGS) + "… and $more more" else report.warnings
        return Result(warnings, report.unknown)
    }

    private class Report {
        val warnings = mutableListOf<String>()
        var unknown = false

        fun add(path: String, problem: String) {
            warnings += "$path: $problem"
        }
    }

    private fun interface Field {
        fun check(report: Report, path: String, value: Any)
    }

    /** Free text, or a value [ConfigJson] checks itself. */
    private val ANY = Field { _, _, _ -> }

    private val FLAG = Field { report, path, value ->
        // The same values optBoolean() accepts.
        val isFlag = value is Boolean || (value is String && listOf("true", "false").any { it.equals(value, ignoreCase = true) })
        if (!isFlag) report.add(path, "is neither true nor false, the default is used")
    }

    private fun number(min: Int, max: Int) = Field { report, path, value ->
        val number = (value as? Number)?.toDouble() ?: (value as? String)?.trim()?.toDoubleOrNull()
        if (number == null || number < min || number > max) report.add(path, "must be a number from $min to $max")
    }

    private fun choice(values: List<String>, ignoreCase: Boolean = true) = Field { report, path, value ->
        val text = value.toString().trim()
        if (text.isNotEmpty() && values.none { it.equals(text, ignoreCase) }) {
            report.unknown = true
            report.add(path, "unknown value, the default is used (${values.joinToString()})")
        }
    }

    private inline fun <reified T> choice(): Field where T : Enum<T>, T : Keyed = choice(enumValues<T>().map { it.key })

    private fun list(item: Field) = Field { report, path, value ->
        if (value !is JSONArray) {
            report.add(path, "must be an array, it is ignored")
            return@Field
        }
        for (i in 0 until value.length()) {
            value.opt(i)?.takeIf { it != JSONObject.NULL }?.let { item.check(report, "$path[$i]", it) }
        }
    }

    private fun section(vararg fields: Pair<String, Field>): Field {
        val known = fields.toMap()
        return Field { report, path, value ->
            if (value !is JSONObject) {
                report.add(path, "must be an object, it is ignored")
                return@Field
            }
            for (key in value.keys()) {
                // Comments and the schema reference of editors.
                if (key.startsWith("_") || key == "\$schema") continue
                val where = join(path, key)
                val field = known[key]
                if (field == null) {
                    val meant = known.keys.firstOrNull { it.equals(key, ignoreCase = true) }
                    report.unknown = true
                    report.add(where, if (meant != null) "unknown field, it is ignored – did you mean $meant?" else "unknown field, it is ignored")
                } else {
                    value.opt(key)?.takeIf { it != JSONObject.NULL }?.let { field.check(report, where, it) }
                }
            }
        }
    }

    /** An object with free names (`resources`). */
    private fun map(item: Field) = Field { report, path, value ->
        if (value !is JSONObject) {
            report.add(path, "must be an object, it is ignored")
            return@Field
        }
        for (key in value.keys()) value.opt(key)?.let { item.check(report, join(path, key), it) }
    }

    /** Field names come from the input as well: no line breaks, not longer than any real one. */
    private fun join(path: String, key: String): String {
        val name = key.filterNot(Char::isISOControl).let { if (it.length > MAX_KEY_LENGTH) it.take(MAX_KEY_LENGTH) + "…" else it }
        return if (path.isEmpty()) name else "$path.$name"
    }

    /** Text or an array, as [ConfigJson] reads it; other types are rejected there. */
    private val ALLOW_LIST = Field { report, path, value ->
        val entries = when (value) {
            is String -> value.split(',')
            is JSONArray -> (0 until value.length()).map { value.opt(it) as? String ?: return@Field }
            else -> return@Field
        }
        if (entries.isNotEmpty() && entries.all(String::isBlank)) {
            report.add(path, "has no host in it, so every host is allowed")
            return@Field
        }
        entries.forEachIndexed { i, entry -> if (entry.isNotBlank() && !isReadable(entry)) report.add("$path[$i]", "cannot be read as a host, it allows nothing") }
    }

    /** Whether [UrlPolicy] gets a host out of an allow list entry that a page can have. */
    fun isReadable(entry: String): Boolean {
        val rule = UrlPolicy.parseEntry(entry) ?: return false
        if (rule.scheme != null && rule.scheme != "http" && rule.scheme != "https") return false
        // "a.example, b.example" as one entry, or a placeholder in the middle of a name.
        return rule.host.none { it.isWhitespace() || it in ",;*" }
    }

    private val KEY_NAME = Field { report, path, value ->
        val name = value.toString()
        if (name.isNotBlank() && Macro.keyCodeOf(name) == null) report.add(path, "unknown key name")
    }

    private val SOUND = Field { report, path, value ->
        val spec = value.toString()
        if (spec.isNotBlank() && !Sounds.isKnown(spec)) report.add(path, "unknown sound, nothing is played")
    }

    // region known fields

    private val REPLACE = list(section("find" to ANY, "with" to ANY, "regex" to FLAG))

    private val SCAN_DATA = section(
        "prefix" to ANY,
        "suffix" to ANY,
        "trim" to FLAG,
        "removeSpaces" to FLAG,
        "case" to ANY,
        "stripLeading" to ANY,
        "stripTrailing" to ANY,
        "replace" to REPLACE,
        "gs1" to ANY,
        "gsReplacement" to ANY,
        "unmatched" to ANY,
        "rules" to list(
            section(
                "name" to ANY,
                "symbologies" to ANY,
                "minLength" to ANY,
                "maxLength" to ANY,
                "startsWith" to ANY,
                "pattern" to ANY,
                "action" to ANY,
                "prefix" to ANY,
                "suffix" to ANY,
                "case" to ANY,
                "stripLeading" to ANY,
                "stripTrailing" to ANY,
                "removeSpaces" to FLAG,
                "replace" to REPLACE,
            ),
        ),
    )

    private val SCANNER = section(
        "enabled" to FLAG,
        "terminator" to choice(ScanTerminator.entries.map { it.key }),
        "injectIntoFocusedField" to FLAG,
        "genericIntent" to choice<GenericIntent>(),
        "engine" to choice<ScanEngine>(),
        "camera" to section(
            "symbologies" to ANY,
            "aim" to ANY,
            "continuous" to FLAG,
            "duplicateDelayMs" to ANY,
            "confirmReads" to ANY,
            "minLength" to ANY,
            "maxLength" to ANY,
            "zoom" to ANY,
            "torch" to FLAG,
            "inverted" to FLAG,
            "beep" to FLAG,
            "vibrate" to FLAG,
            "timeoutSeconds" to ANY,
        ),
        "data" to SCAN_DATA,
        "ocr" to section(
            "enabled" to FLAG,
            "mode" to ANY,
            "pattern" to ANY,
            "startInOcr" to FLAG,
            "confirmReads" to ANY,
            "minLength" to ANY,
            "maxLength" to ANY,
            "charset" to ANY,
        ),
        "nfc" to section(
            "enabled" to FLAG,
            "read" to ANY,
            "uidFormat" to ANY,
            "uidReversed" to FLAG,
            "uidSeparator" to ANY,
            "ndefRecord" to ANY,
            "beep" to FLAG,
            "vibrate" to FLAG,
        ),
        "queue" to section(
            "enabled" to FLAG,
            "maxPending" to ANY,
            "timeoutMs" to ANY,
            "navigationGraceMs" to ANY,
            "settleMs" to ANY,
            "waitForFieldClear" to FLAG,
        ),
    )

    private val INJECTION = section(
        "match" to section("url" to ANY, "type" to choice<MatchType>(), "source" to ANY),
        "when" to choice<InjectionTiming>(),
        "frames" to choice(listOf("main", "all"), ignoreCase = false),
        "css" to ANY,
        "js" to ANY,
        "html" to ANY,
        "position" to choice<HtmlPosition>(),
    )

    private val PROFILE = section(
        "id" to ANY,
        "name" to ANY,
        "startUrl" to ANY,
        "color" to ANY,
        "allowList" to ALLOW_LIST,
        "launchOnStartup" to FLAG,
        "userAgent" to ANY,
        "clearCacheOnStart" to FLAG,
        "clearCookiesOnStart" to FLAG,
        "allowFileUpload" to FLAG,
        "allowDownloads" to FLAG,
        "viewport" to section(
            "mode" to choice<ViewportMode>(),
            "width" to number(0, 4096),
            "initialScale" to number(0, 1000),
            "fitToScreen" to FLAG,
            "textZoom" to number(25, 400),
            "pinchZoom" to FLAG,
            "metaOverride" to ANY,
        ),
        // Version 1 kept these two on the profile itself.
        "textZoom" to number(25, 400),
        "pinchZoom" to FLAG,
        "keyboard" to section(
            "soft" to choice<SoftKeyboard>(),
            "showOnFocus" to FLAG,
            "showOnPageLoad" to FLAG,
            "backKey" to ANY,
            "remap" to list(section("key" to KEY_NAME, "send" to ANY)),
            "hotkeys" to section(*HotkeyAction.entries.map { it.key to KEY_NAME }.toTypedArray()),
            "longPressDigitsAsF" to FLAG,
        ),
        "injections" to list(INJECTION),
        "errorPages" to section("template" to ANY, "showHttpErrors" to FLAG, "autoRetry" to FLAG),
        "sounds" to section("scanOk" to SOUND, "error" to SOUND),
        "kiosk" to section(
            "hideToolbar" to FLAG,
            "immersive" to FLAG,
            "keepScreenOn" to FLAG,
            "orientation" to choice<ScreenOrientation>(),
        ),
        "idle" to section("minutes" to ANY, "warnSeconds" to ANY, "clearData" to FLAG),
        "scanner" to SCANNER,
    )

    private val ROOT = section(
        "version" to ANY,
        "global" to section(
            "adminPassword" to ANY,
            "adminPasswordHash" to ANY,
            "exitPassword" to ANY,
            "exitPasswordHash" to ANY,
            "hideExit" to FLAG,
            "language" to ANY,
            "trustedCertificates" to list(ANY),
            "branding" to section("title" to ANY, "subtitle" to ANY, "color" to ANY, "logo" to ANY),
        ),
        "resources" to map(section("text" to ANY, "base64" to ANY)),
        "profiles" to list(PROFILE),
    )

    // endregion
}
