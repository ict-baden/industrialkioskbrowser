package de.ictbaden.industrialkioskbrowser.web

/**
 * Error codes shown next to translated error messages, so support can identify a message in any
 * language (richtlinien/13-sprachen.md). Listed in docs/error-codes.md – never reuse a number.
 */
object ErrorCodes {
    const val HOST_NOT_FOUND = "IKB-0001"
    const val NO_CONNECTION = "IKB-0002"
    const val TIMEOUT = "IKB-0003"
    const val SSL_HANDSHAKE = "IKB-0004"
    const val PAGE_NOT_AVAILABLE = "IKB-0005"
    const val HTTP_ERROR = "IKB-0006"
    const val CERTIFICATE = "IKB-0007"
    const val PAGE_NOT_ALLOWED = "IKB-0010"
    const val SCAN_TARGET_NOT_ALLOWED = "IKB-0011"
    const val DOWNLOADS_DISABLED = "IKB-0012"
    const val DOWNLOAD_UNSUPPORTED = "IKB-0013"
    const val DOWNLOAD_NOT_ALLOWED = "IKB-0014"
    const val FILE_UPLOAD_DISABLED = "IKB-0015"
    const val FILE_CHOOSER_MISSING = "IKB-0016"
    const val PROFILE_NOT_FOUND = "IKB-0020"
    const val CAMERA_PERMISSION_DENIED = "IKB-0030"
    const val CAMERA_UNAVAILABLE = "IKB-0031"
    const val OCR_UNAVAILABLE = "IKB-0032"
    const val NFC_OFF = "IKB-0033"
    const val NFC_NO_DATA = "IKB-0034"
    const val SCAN_QUEUE_FULL = "IKB-0040"
    const val SCAN_QUEUE_TIMEOUT = "IKB-0041"
    const val SCAN_QUEUE_PAGE_LEFT = "IKB-0042"
    const val SCAN_QUEUE_CLOSED = "IKB-0043"
    const val SCAN_FORMAT = "IKB-0044"
    const val PROVISIONING = "IKB-0100"
    const val IMPORT_INVALID = "IKB-0101"
    const val FILE_UNREADABLE = "IKB-0102"
    const val EXPORT_FAILED = "IKB-0103"
    const val CONFIG_TOO_LARGE = "IKB-0104"
    const val CERTIFICATE_IMPORT = "IKB-0105"
    const val PASSWORD_LOCKED = "IKB-0106"
}
