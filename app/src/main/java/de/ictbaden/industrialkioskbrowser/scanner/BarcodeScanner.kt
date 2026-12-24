package de.ictbaden.industrialkioskbrowser.scanner

data class ScanResult(
    val data: String,
    /** As the source reported it; the page gets it unchanged. */
    val symbology: String?,
    val source: String,
    val timestamp: Long = System.currentTimeMillis(),
    /** Canonical name ([Symbologies]) when the source knows more than [symbology] says, see [canonicalSymbology]. */
    val type: String? = null,
) {
    /** What the rules of `scanner.data` compare, `null` when unknown. */
    val canonicalSymbology: String? get() = type ?: Symbologies.of(symbology, data)
}

/** A vendor scanner integration. All calls happen on the main thread. */
interface BarcodeScanner {
    val name: String

    /** Registers for scan results and prepares the vendor service. */
    fun start(onScan: (ScanResult) -> Unit)

    /** Releases everything acquired in [start]. */
    fun stop()

    fun setEnabled(enabled: Boolean)

    /** Starts (`true`), stops (`false`) or toggles (`null`) the scan beam. */
    fun softTrigger(start: Boolean?)
}

/** Used on devices without a supported scanner service; intents are still handled by [GenericIntentReceiver]. */
class NoScanner : BarcodeScanner {
    override val name = "No hardware scanner"
    override fun start(onScan: (ScanResult) -> Unit) = Unit
    override fun stop() = Unit
    override fun setEnabled(enabled: Boolean) = Unit
    override fun softTrigger(start: Boolean?) = Unit
}
