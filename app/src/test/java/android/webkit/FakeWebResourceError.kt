package android.webkit

/** In this package because the constructor of [WebResourceError] is not visible outside of it. */
class FakeWebResourceError(private val code: Int, private val text: String) : WebResourceError() {
    override fun getErrorCode() = code
    override fun getDescription() = text
}
