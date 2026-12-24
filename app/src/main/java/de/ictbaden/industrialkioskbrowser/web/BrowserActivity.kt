package de.ictbaden.industrialkioskbrowser.web

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.net.http.SslCertificate
import android.net.http.SslError
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.security.KeyChain
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.ClientCertRequest
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.HttpAuthHandler
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebHistoryItem
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.addCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.annotation.VisibleForTesting
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import de.ictbaden.industrialkioskbrowser.BuildConfig
import de.ictbaden.industrialkioskbrowser.R
import de.ictbaden.industrialkioskbrowser.admin.AdminActivity
import de.ictbaden.industrialkioskbrowser.config.AppConfig
import de.ictbaden.industrialkioskbrowser.config.ConfigStore
import de.ictbaden.industrialkioskbrowser.config.InjectionTiming
import de.ictbaden.industrialkioskbrowser.config.Profile
import de.ictbaden.industrialkioskbrowser.config.ViewportMode
import de.ictbaden.industrialkioskbrowser.provisioning.Provisioning
import de.ictbaden.industrialkioskbrowser.config.ScanTerminator
import de.ictbaden.industrialkioskbrowser.config.ScreenOrientation
import de.ictbaden.industrialkioskbrowser.scanner.CameraScanActivity
import de.ictbaden.industrialkioskbrowser.scanner.CameraScanBus
import de.ictbaden.industrialkioskbrowser.scanner.NfcReader
import de.ictbaden.industrialkioskbrowser.scanner.NoScanner
import de.ictbaden.industrialkioskbrowser.scanner.ScanEngineDetector
import de.ictbaden.industrialkioskbrowser.scanner.ScanFormatter
import de.ictbaden.industrialkioskbrowser.scanner.ScanResult
import de.ictbaden.industrialkioskbrowser.scanner.ScannerManager
import de.ictbaden.industrialkioskbrowser.ui.ActionSheet
import de.ictbaden.industrialkioskbrowser.ui.AppLanguage
import de.ictbaden.industrialkioskbrowser.ui.Brand
import de.ictbaden.industrialkioskbrowser.ui.Dialogs
import de.ictbaden.industrialkioskbrowser.ui.MainActivity
import de.ictbaden.industrialkioskbrowser.web.NetworkRetry.Reload
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/** One browser session for one [Profile]. */
class BrowserActivity : AppCompatActivity(), BridgeHandler.Host {

    private lateinit var profile: Profile
    private lateinit var webView: WebView
    private lateinit var toolbar: View
    private lateinit var titleView: TextView
    private lateinit var subtitleView: TextView
    private lateinit var progress: LinearProgressIndicator
    private lateinit var backButton: ImageButton
    private lateinit var scanButton: ImageButton
    private lateinit var keyboardButton: ImageButton
    private lateinit var scanPendingView: TextView
    private lateinit var scanner: ScannerManager
    private lateinit var nfc: NfcReader
    private lateinit var config: AppConfig
    private lateinit var keyboard: KeyboardController
    private lateinit var sounds: Sounds
    private var brandColor = 0

    private var bridge: BridgeHandler? = null
    private var bridgeAtDocumentStart = false
    private var injectionsAtDocumentStart = false
    private val bridgeScript by lazy { assets.open("js/bridge.js").bufferedReader().use { it.readText() } }
    private val documentStartScript by lazy {
        listOfNotNull(
            InjectionScripts.viewport(profile.viewport),
            InjectionScripts.build(profile.injections, InjectionTiming.DOCUMENT_START, config),
        ).joinToString("\n").ifEmpty { null }
    }
    private val pageLoadedScript by lazy { InjectionScripts.build(profile.injections, InjectionTiming.PAGE_LOADED, config) }
    private val assetLoader by lazy {
        WebViewAssetLoader.Builder()
            .setDomain(UrlPolicy.ASSET_HOST)
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .addPathHandler(ResourcePathHandler.PATH, ResourcePathHandler { config })
            .build()
    }

    private var pagePolicy = PagePolicy.NONE

    /** Scans waiting for the page to be ready (`scanner.queue`); see [ScanQueue]. */
    @VisibleForTesting
    internal lateinit var scanQueue: ScanQueue<ScanResult>
    private val queuePump = Runnable { scanQueue.pump() }

    /** Counts page loads, so callbacks of an older page are recognised and ignored. */
    private var pageGeneration = 0
    private var loadedGeneration = -1
    private var scannerWanted = true

    /** The address behind the error page on screen; "Try again" and *Reload* load it. */
    private var failedUrl: String? = null

    /** The data of the session before is being deleted; the start page follows by itself. */
    private var clearing = false
    private val backPresses = BackPressCounter(BACK_PRESSES_FOR_MENU, BACK_PRESSES_WINDOW_MS, SystemClock::uptimeMillis)

    /** Loads the page behind a connection error page again without being asked. */
    private val pageRetry = ErrorPageRetry(
        object : ErrorPageRetry.Host {
            override fun retryUrl() = failedUrl?.takeIf { lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && statusPageShown() }

            override fun load(url: String) = webView.loadUrl(url)
        },
    )

    /** Address of the main-frame navigation the WebView last started; written from the WebView's IO thread too. */
    @Volatile
    private var navigationUrl: String? = null
    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null
    private var pendingPermission: PermissionRequest? = null
    private val clientCertAliases = ConcurrentHashMap<String, String>()

    private val fileChooser = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        // In another app, where nobody sees a use. Whoever brings a file has been at work, otherwise the time decides.
        if (result.resultCode == Activity.RESULT_OK || !IdleClock.isOver) used()
        fileChooserCallback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data))
        fileChooserCallback = null
    }

    /** Camera scanning on devices without a scan engine; the result goes the same way as a hardware scan. */
    private val cameraScan = registerForActivityResult(CameraScanActivity.Contract()) { scan ->
        scan?.let(scanner::deliver)
    }

    /** Codes of the camera in continuous mode, while the camera screen stays open. */
    private val continuousScan: (ScanResult) -> Unit = { scan -> scanner.deliver(scan) }

    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        pendingPermission?.let { if (granted) it.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) else it.deny() }
        pendingPermission = null
    }

    override val profileId get() = profile.id
    override val scannerName get() = scanner.scanner.name
    override val scannerEnabled get() = scanner.enabled

    override fun setScannerEnabledByPage(enabled: Boolean) {
        scannerWanted = enabled
        updateScannerState()
    }

    override fun softTrigger(start: Boolean?) = scanner.softTrigger(start)

    override val ocrAvailable get() = profile.scanner.ocr.enabled && ScanEngineDetector.hasCamera(this)
    override val nfcAvailable get() = nfc.available
    override val nfcOn get() = nfc.switchedOn
    override val scansPending get() = scanQueue.pending
    override val scanReady get() = scanQueue.isReady

    override fun pageBusy(timeoutMs: Long?) = scanQueue.busy(timeoutMs)

    override fun pageReady() = scanQueue.ready()

    /** Text recognition with the camera (`scanner.ocr`), whatever scanner the profile reads barcodes with. */
    override fun startOcr() {
        if (!scannerWanted || !ocrAvailable) return
        cameraScan.launch(CameraScanActivity.Request(requestedOrientation, profile.id, text = true))
    }

    /** A new managed configuration from the MDM, applied while the browser is in front; [configListener] restarts. */
    private val restrictionsReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Provisioning.applyAll(context)
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    /** `idle`: a new session when nobody has used the browser for a while. Runs while the browser is in front. */
    private lateinit var idlePolicy: IdlePolicy
    private val idleCheck = Runnable { checkIdle(scanQueue.isWorking) }
    private var idleNotice: AlertDialog? = null

    /** A dialog, a selection list of the page or the notification shade lies above this screen. */
    private var covered = false

    /** Registered while the browser is in front; called on a background thread. */
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            mainHandler.post(pageRetry::networkAvailable)
        }
    }

    // Only while in front: a paused session checks in onResume, a restart from the background would push it to the front.
    private val configCheck = Runnable { if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) restartIfConfigChanged() }

    /**
     * Registered while the browser is in front: a configuration broadcast, a configuration file or the MDM
     * changed the store. The check runs afterwards on the UI thread, outside the store's lock.
     */
    private val configListener: (AppConfig) -> Unit = {
        mainHandler.removeCallbacks(configCheck)
        mainHandler.post(configCheck)
    }

    /** Configuration files have no change broadcast: they are looked at every few seconds while the browser is in front. */
    private val fileCheck = object : Runnable {
        override fun run() {
            Provisioning.applyFiles(this@BrowserActivity)
            mainHandler.postDelayed(this, Provisioning.FILE_CHECK_INTERVAL_MS)
        }
    }

    /**
     * Allow list, start URL, injections etc. are read when the session starts. When the settings,
     * a configuration file or the MDM changed this profile, the session starts again with the new
     * configuration; a removed profile closes it. Passwords are read when needed and don't count.
     */
    private fun restartIfConfigChanged(): Boolean {
        if (isFinishing) return true
        val current = ConfigStore.get(this).config
        if (current === config) return false
        val updated = current.profile(profile.id)
        // The session goes on with the new configuration: the profile list need not open the startup profile for it.
        if (updated != null) Provisioning.takeArrived()
        if (updated == profile && current.resources == config.resources && withoutPasswords(current) == withoutPasswords(config)) {
            config = current
            return false
        }
        Log.i(TAG, "Configuration of profile ${profile.id} changed, restarting the session")
        // The new session is created with the new language; without this it only changed on the profile list.
        if (current.global.language != config.global.language) AppLanguage.apply(current.global.language)
        scanQueue.close()
        if (updated != null) startAgain()
        finish()
        return true
    }

    /** The session goes on in a new screen, so whoever is signed in stays signed in. */
    private fun startAgain() = startActivity(Intent(intent).putExtra(EXTRA_GOES_ON, true))

    private fun withoutPasswords(config: AppConfig) = config.global.copy(adminPasswordHash = null, exitPasswordHash = null)

    /**
     * A certificate error is overridden only when the WebView reports "unknown CA" and the server certificate
     * is signed by a CA from `global.trustedCertificates` for this host, or pinned there. The WebView names
     * only the most serious problem, so host name and dates are checked in [CustomTrust] as well.
     */
    private fun configuredTrust(error: SslError): CustomTrust.Verdict {
        val entries = config.global.trustedCertificates
        if (entries.isEmpty() || error.primaryError != SslError.SSL_UNTRUSTED) return CustomTrust.Verdict.UNKNOWN
        val other = listOf(SslError.SSL_NOTYETVALID, SslError.SSL_EXPIRED, SslError.SSL_IDMISMATCH, SslError.SSL_DATE_INVALID, SslError.SSL_INVALID)
        if (other.any(error::hasError)) return CustomTrust.Verdict.UNKNOWN
        val der = SslCertificate.saveState(error.certificate).getByteArray("x509-certificate") ?: return CustomTrust.Verdict.UNKNOWN
        return runCatching {
            val server = CustomTrust.parseCertificates(der).first()
            CustomTrust.from(entries, config.resources).check(server, error.url?.let(UrlPolicy::hostOf))
        }.onFailure { Log.w(TAG, "Checking the server certificate failed", it) }.getOrDefault(CustomTrust.Verdict.UNKNOWN)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        config = ConfigStore.get(this).config
        profile = config.profile(intent.getStringExtra(EXTRA_PROFILE_ID)) ?: run {
            Toast.makeText(this, withCode(getString(R.string.profile_not_found), ErrorCodes.PROFILE_NOT_FOUND), Toast.LENGTH_LONG).show()
            finish()
            return
        }
        idlePolicy = IdlePolicy(profile.idle)
        savedInstanceState?.getLong(STATE_LAST_USE)?.takeIf { it > 0 }?.let(IdleClock::restore)
        // Also when the time ran out before this session, e.g. on the profile list: the data of the last user is still there.
        val afterIdle = (savedInstanceState == null && intent.getBooleanExtra(EXTRA_IDLE_RESET, false)) ||
            idlePolicy.isOver(SystemClock.elapsedRealtime(), IdleClock.lastUse)
        when {
            // The rules of the session before count, too: another profile was opened after its time.
            afterIdle || IdleClock.isOver -> IdleClock.clear()
            // Opened from the profile list shortly before the time is over: no countdown for whoever has just tapped it.
            savedInstanceState == null && IdleClock.lastUse != null -> IdleClock.touch()
        }
        // The same session once more, brought back by Android or started by [startAgain]: that must not sign anybody out.
        val goesOn = savedInstanceState != null || intent.getBooleanExtra(EXTRA_GOES_ON, false)
        // After a start of the app the last user may be long gone. Nobody knows, so the data goes as after the time without use.
        val deleteData = idlePolicy.isOn && profile.idle.clearData && (afterIdle || !(goesOn || IdleClock.knowsData))
        IdleClock.open(idlePolicy, knowsData = deleteData || IdleClock.knowsData || (goesOn && IdleClock.lastUse != null))
        intent.removeExtra(EXTRA_IDLE_RESET)
        intent.removeExtra(EXTRA_GOES_ON)

        setContentView(R.layout.activity_browser)
        toolbar = findViewById(R.id.toolbar)
        titleView = findViewById(R.id.title)
        subtitleView = findViewById(R.id.subtitle)
        progress = findViewById(R.id.progress)
        backButton = findViewById(R.id.back)
        scanButton = findViewById(R.id.scan)
        keyboardButton = findViewById(R.id.keyboard)
        scanPendingView = findViewById(R.id.scanPending)
        applyBranding()
        applyInsets()
        scanQueue = ScanQueue(profile.scanner.queue, SystemClock::uptimeMillis, QueueHost())
        // The first page is requested below; onPageStarted only comes once the server answered.
        scanQueue.navigationRequested()

        scanner = ScannerManager(
            this,
            genericIntent = profile.scanner.genericIntent,
            engine = profile.scanner.engine,
            launchCamera = {
                val ocr = profile.scanner.ocr
                cameraScan.launch(CameraScanActivity.Request(requestedOrientation, profile.id, text = ocr.enabled && ocr.startInOcr))
            },
            onScannerChanged = { scanButton.isVisible = scanner.scanner !is NoScanner },
            onScan = ::onScan,
        )
        CameraScanBus.listener = continuousScan
        nfc = NfcReader(
            this,
            onScan = { scan -> scanner.deliver(scan) },
            onEmpty = { toast(withCode(getString(R.string.nfc_no_data), ErrorCodes.NFC_NO_DATA)) },
        )
        sounds = Sounds(this, config)
        scannerWanted = profile.scanner.enabled
        applyKioskSettings()

        webView = KioskWebView(this).apply { if (idlePolicy.isOn) onTyped = { mainHandler.post(::used) } }
        findViewById<ViewGroup>(R.id.webContainer).addView(
            webView,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        keyboard = KeyboardController(this, webView, profile.keyboard, ::perform)
        keyboard.onPageStarted()
        setupToolbar()
        configureWebView()
        onBackPressedDispatcher.addCallback(this) {
            when {
                // Before the page and before the macro of keyboard.backKey: both could keep the menu out of reach.
                backPresses.pressed() -> showMenu()
                !keyboard.onBack() -> perform(BrowserAction.BACK)
            }
        }

        if (savedInstanceState == null || afterIdle || webView.restoreState(savedInstanceState) == null) {
            clearDataAndStart(everything = deleteData)
        } else if (statusPageShown()) {
            // Of an error page the WebView restores the entry but not the content: a white page without a button.
            failedUrl = savedInstanceState.getString(STATE_FAILED_URL)
            loadFailedPage()
        }
        updateScannerState()
        updateNavigation()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
        outState.putString(STATE_FAILED_URL, failedUrl)
        IdleClock.lastUse?.let { outState.putLong(STATE_LAST_USE, it) }
    }

    override fun onResume() {
        super.onResume()
        ContextCompat.registerReceiver(
            this,
            restrictionsReceiver,
            IntentFilter(Intent.ACTION_APPLICATION_RESTRICTIONS_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        ConfigStore.get(this).addListener(configListener)
        runCatching { getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(networkCallback) }
            .onFailure { Log.w(TAG, "No network callback, an error page does not notice a new network", it) }
        Provisioning.applyAll(this)
        if (restartIfConfigChanged()) return
        // The device may have slept for hours: no countdown for whoever switches it on, whatever the page was doing then.
        if (idlePolicy.isOver(SystemClock.elapsedRealtime(), IdleClock.lastUse)) return resetSession()
        checkIdle(scanQueue.isWorking)
        mainHandler.postDelayed(fileCheck, Provisioning.FILE_CHECK_INTERVAL_MS)
        pageRetry.resumed()
        webView.onResume()
        scanner.start()
        if (profile.scanner.enabled) nfc.start(profile.scanner.nfc)
        if (profile.kiosk.immersive) hideSystemBars()
    }

    override fun onPause() {
        unregisterReceiver(restrictionsReceiver)
        ConfigStore.get(this).removeListener(configListener)
        mainHandler.removeCallbacks(configCheck)
        mainHandler.removeCallbacks(fileCheck)
        mainHandler.removeCallbacks(idleCheck)
        closeIdleNotice()
        covered = false
        runCatching { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(networkCallback) }
        pageRetry.paused()
        scanner.stop()
        nfc.stop()
        webView.onPause()
        CookieManager.getInstance().flush()
        super.onPause()
    }

    override fun onDestroy() {
        if (::scanQueue.isInitialized) scanQueue.close()
        mainHandler.removeCallbacks(queuePump)
        CameraScanBus.clear(continuousScan)
        if (::nfc.isInitialized) nfc.release()
        bridge?.release()
        if (::webView.isInitialized) {
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.destroy()
        }
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Touches in a dialog or a selection list are not reported to this screen, but somebody has closed it. Opening
        // does not count: a page can ask for a sign-in by itself, and after a reset nobody is there.
        if (hasFocus && covered) used()
        covered = !hasFocus && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        if (hasFocus && profile.kiosk.immersive) hideSystemBars()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        used() // hotkeys and remapped keys do not get as far as onUserInteraction
        return (::keyboard.isInitialized && keyboard.dispatch(event)) || super.dispatchKeyEvent(event)
    }

    /** Touches, among others. */
    override fun onUserInteraction() = used()

    // region idle

    /** Somebody is there: the time without use starts again. */
    private fun used() {
        // Android also reports a use when this screen starts another one. After a reset that is the next session: a
        // device nobody has touched would go on resetting itself.
        if (isFinishing) return
        val first = IdleClock.lastUse == null
        IdleClock.touch()
        if ((first || idleNotice != null) && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) checkIdle(working = false)
    }

    private fun checkIdle(working: Boolean) {
        mainHandler.removeCallbacks(idleCheck)
        when (val step = idlePolicy.check(SystemClock.elapsedRealtime(), IdleClock.lastUse, working)) {
            is IdlePolicy.Step.Wait -> {
                closeIdleNotice()
                step.ms?.let { mainHandler.postDelayed(idleCheck, it) }
            }
            IdlePolicy.Step.Working -> {
                IdleClock.touch()
                checkIdle(working = false)
            }
            is IdlePolicy.Step.Warn -> {
                showIdleNotice(step.seconds)
                mainHandler.postDelayed(idleCheck, step.ms)
            }
            IdlePolicy.Step.Reset -> resetSession()
        }
    }

    /** Whatever closes it – button, back, a key, a tap next to it – means that somebody is there. */
    private fun showIdleNotice(seconds: Int) {
        val text = resources.getQuantityString(R.plurals.idle_message, seconds, seconds)
        idleNotice?.let {
            it.setMessage(text)
            return
        }
        val notice = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.idle_title)
            .setMessage(text)
            .setPositiveButton(R.string.idle_continue, null)
            .create()
        notice.setCanceledOnTouchOutside(true)
        notice.setOnKeyListener { _, _, event ->
            if (event.action == KeyEvent.ACTION_UP) notice.cancel()
            false
        }
        notice.setOnDismissListener { if (idleNotice === notice) used() }
        idleNotice = notice
        notice.show()
    }

    private fun closeIdleNotice() {
        val notice = idleNotice ?: return
        idleNotice = null
        notice.dismiss()
    }

    /** A new session as after a new configuration: history, session storage and open dialogs are gone with this one. */
    private fun resetSession() {
        Log.i(TAG, "Nobody has used the browser for ${profile.idle.minutes} minutes, starting a new session")
        closeIdleNotice()
        IdleClock.clear()
        scanQueue.close()
        startActivity(Intent(intent).putExtra(EXTRA_IDLE_RESET, true))
        finish()
        // Android destroys this screen some time after the next one is there. Until then the page would go on, and
        // could write back the sign-in the next session is just deleting.
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.destroy()
    }

    // endregion

    /** Browser actions triggered by toolbar, hotkeys, macros and the back key. */
    private fun perform(action: BrowserAction) {
        when (action) {
            BrowserAction.BACK -> stepsBack()?.let(webView::goBackOrForward) ?: showMenu()
            BrowserAction.FORWARD -> if (webView.canGoForward()) webView.goForward()
            BrowserAction.STOP -> webView.stopLoading()
            BrowserAction.HOME -> loadStart()
            BrowserAction.RELOAD -> reloadPage()
            BrowserAction.SCAN -> scanner.softTrigger(null)
            BrowserAction.MENU -> showMenu()
            BrowserAction.TOGGLE_KEYBOARD -> keyboard.toggleSoftKeyboard()
        }
    }

    // region setup

    private fun applyKioskSettings() {
        requestedOrientation = when (profile.kiosk.orientation) {
            ScreenOrientation.AUTO -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            ScreenOrientation.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
            ScreenOrientation.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
        }
        if (profile.kiosk.keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        toolbar.isVisible = !profile.kiosk.hideToolbar
    }

    /** Profile/brand color behind toolbar and status bar; title shows the profile until a page loads. */
    private fun applyBranding() {
        brandColor = Brand.color(this, config, profile)
        val onColor = Brand.onColor(brandColor)
        findViewById<View>(R.id.root).setBackgroundColor(brandColor)
        Brand.applySystemBars(this, brandColor)
        titleView.setTextColor(onColor)
        subtitleView.setTextColor(Brand.onColorSecondary(brandColor))
        listOf<ImageButton>(backButton, scanButton, keyboardButton, findViewById(R.id.menu)).forEach {
            it.imageTintList = ColorStateList.valueOf(onColor)
        }
        progress.setIndicatorColor(if (Brand.isLight(brandColor)) Brand.darker(brandColor, 0.4f) else brandColor)
        titleView.text = profile.name
        showAddress(profile.startUrl)
    }

    /** Toolbar extends under the status bar; content stays clear of navigation bar and keyboard. */
    private fun applyInsets() {
        val root = findViewById<View>(R.id.root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            toolbar.updatePadding(top = bars.top)
            root.updatePadding(
                left = bars.left,
                right = bars.right,
                top = if (toolbar.isVisible) 0 else bars.top,
                bottom = maxOf(bars.bottom, ime.bottom),
            )
            insets
        }
    }

    private fun showAddress(url: String) {
        val secure = url.startsWith("https://", ignoreCase = true)
        subtitleView.text = Brand.address(this, url)
        val lock = if (secure) ContextCompat.getDrawable(this, R.drawable.ic_lock)?.mutate() else null
        lock?.let {
            val size = (12 * resources.displayMetrics.density).toInt()
            it.setBounds(0, 0, size, size)
            it.setTint(Brand.onColorSecondary(brandColor))
        }
        subtitleView.setCompoundDrawablesRelative(lock, null, null, null)
    }

    private fun hideSystemBars() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun setupToolbar() {
        backButton.setOnClickListener { stepsBack()?.let(webView::goBackOrForward) }
        findViewById<View>(R.id.menu).setOnClickListener { showMenu() }
        scanButton.isVisible = scanner.scanner !is NoScanner
        scanButton.setOnClickListener { scanner.softTrigger(null) }
        keyboardButton.isVisible = keyboard.softKeyboardAvailable && !profile.keyboard.showOnFocus
        keyboardButton.setOnClickListener { keyboard.toggleSoftKeyboard() }
    }

    private fun configureWebView() {
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mediaPlaybackRequiresUserGesture = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            val viewport = profile.viewport
            // DEVICE ignores the page's viewport width and lays out at screen width.
            useWideViewPort = viewport.mode != ViewportMode.DEVICE
            loadWithOverviewMode = viewport.fitToScreen
            setSupportZoom(viewport.pinchZoom)
            builtInZoomControls = viewport.pinchZoom
            displayZoomControls = false
            textZoom = viewport.textZoom
            profile.userAgent?.let { userAgentString = it.replace("{default}", WebSettings.getDefaultUserAgent(this@BrowserActivity)) }
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }
        if (profile.viewport.initialScale > 0) webView.setInitialScale(profile.viewport.initialScale)
        webView.webViewClient = Client()
        webView.webChromeClient = Chrome()
        webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            // A link or form answered with a file: no page follows.
            scanQueue.navigationAbandoned()
            pageRetry.stop()
            download(url, userAgent, contentDisposition, mimeType)
        }
        installBridge()
        installDocumentStartScript()
    }

    /** Viewport override and document-start injections; they check the URL themselves, so they match all origins. */
    @SuppressLint("RequiresFeature") // guarded by isSupported()
    private fun installDocumentStartScript() {
        val script = documentStartScript ?: return
        if (isSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(webView, script, setOf("*"))
            injectionsAtDocumentStart = true
        } else {
            Log.w(TAG, "DOCUMENT_START_SCRIPT unsupported, injecting after page load")
        }
    }

    @SuppressLint("RequiresFeature") // guarded by isSupported()
    private fun installBridge() {
        val rules = UrlPolicy.bridgeOriginRules(profile)
        val handler = BridgeHandler(this, this)
        if (isSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            try {
                WebViewCompat.addWebMessageListener(webView, BridgeHandler.JS_OBJECT_NAME, rules, handler)
                bridge = handler
            } catch (e: IllegalArgumentException) {
                Log.e(TAG, "Invalid bridge origin rules $rules", e)
            }
        }
        if (bridge == null) {
            Log.w(TAG, "JS bridge disabled")
            handler.release()
            return
        }
        if (isSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(webView, bridgeScript, rules)
            bridgeAtDocumentStart = true
        }
    }

    private fun isSupported(feature: String) =
        runCatching { WebViewFeature.isFeatureSupported(feature) }.getOrDefault(false)

    /** The start page only loads once the data is gone, otherwise it would still be signed in or find old content. */
    private fun clearDataAndStart(everything: Boolean) {
        val cache = everything || profile.clearCacheOnStart
        val cookies = everything || profile.clearCookiesOnStart
        clearing = cache || cookies
        if (!clearing) {
            loadStart()
            return
        }
        BrowsingData.clear(webView, cache, cookies) {
            clearing = false
            if (!isDestroyed) loadStart()
        }
    }

    // endregion

    private fun loadStart() {
        if (clearing) return
        failedUrl = null
        pageRetry.stop()
        webView.loadUrl(profile.startUrl)
    }

    /** *Reload* on an error page means the address that failed: `reload()` would only show the error page again. */
    private fun reloadPage() {
        if (statusPageShown()) loadFailedPage() else webView.reload()
    }

    /** Without a known address (a session of an older version was restored) it starts over. */
    private fun loadFailedPage() {
        val url = failedUrl ?: return loadStart()
        pageRetry.asked()
        webView.loadUrl(url)
    }

    /** Switches the scanner and holds back what still waits: nothing is typed into a page that does not want scans. */
    private fun updateScannerState() {
        scanner.enabled = scannerWanted
        scanQueue.held = !scannerWanted
        scanButton.alpha = if (scannerWanted) 1f else 0.4f
    }

    private fun updateNavigation() {
        backButton.isEnabled = stepsBack() != null
        backButton.alpha = if (backButton.isEnabled) 1f else 0.4f
    }

    /** A web page outside the allow list; the addresses of status pages (`data:`) are no web pages. */
    private fun isForeign(url: String) =
        (url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)) && !UrlPolicy.isAllowed(url, profile)

    /** History steps for "back", skipping error pages and what the allow list blocks ([BackNavigation]); `null` when there is nothing to go back to. */
    private fun stepsBack(): Int? {
        val history = webView.copyBackForwardList()
        val urls = (0 until history.size).map { index ->
            history.getItemAtIndex(index)?.let { item -> if (isStatusEntry(item) || isForeign(item.url)) StatusPage.BASE_URL else item.url }
        }
        return BackNavigation.stepsBack(urls, history.currentIndex, failedUrl)
    }

    /** Status pages are data loads: depending on the WebView the entry reports BASE_URL (history URL) or a data: URL. */
    private fun isStatusEntry(item: WebHistoryItem) = listOf(item.url, item.originalUrl).any { it != null && isStatusUrl(it) }

    private fun isStatusUrl(url: String) = BackNavigation.isStatusPage(url) || url.startsWith("data:")

    private fun statusPageShown() =
        BackNavigation.isStatusPage(webView.url) || webView.copyBackForwardList().currentItem?.let(::isStatusEntry) == true

    // region scanning

    /** Every scan source ends here: format, confirm with the scan tone, then deliver now or queue. */
    @VisibleForTesting
    internal fun onScan(raw: ScanResult) {
        if (IdleClock.isOver && !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            // From the camera, left open above this screen: the scan belongs to the next user, and this session ends
            // as soon as he comes back to the browser.
            scansDropped(listOf(raw), ScanQueue.DropReason.CLOSED)
            return
        }
        used()
        // scanner.data: prefix, suffix, rules … – for every scanner, not only the camera.
        val formatted = try {
            ScanFormatter.format(raw.data, raw.canonicalSymbology, profile.scanner.data)
        } catch (e: RuntimeException) {
            // A replacement stored by 1.0.1 or older that cannot be applied (imports are checked since). Entering
            // the code without it would book something else than the administrator wanted.
            Log.w(TAG, "scanner.data cannot be applied", e)
            scansDropped(listOf(raw), R.string.scan_drop_format, ErrorCodes.SCAN_FORMAT)
            return
        }
        if (formatted == null) {
            Log.i(TAG, "Scan dropped by scanner.data")
            return
        }
        val scan = raw.copy(data = formatted)
        // The worker hears right away that the code was read, even when it has to wait in the queue.
        sounds.play(profile.sounds.scanOk)
        if (profile.scanner.queue.enabled) scanQueue.offer(scan) else deliverScan(scan, retry = false)
    }

    /**
     * Hands one scan to the current page and answers the queue through [ScanQueue.delivered] (which
     * ignores it when the queue is off). Page policy and terminator are those of the page that gets it.
     */
    private fun deliverScan(scan: ScanResult, retry: Boolean) {
        val template = pagePolicy.navigateTemplate
        if (template != null) {
            when (val target = ScanScripts.navigationTarget(template, scan.data, webView.url)) {
                // Usually looks something up or navigates itself: treated like a form that was sent.
                is ScanScripts.Target.Script -> webView.evaluateJavascript(target.js) { scanQueue.delivered(ScanQueue.Outcome.SUBMITTED) }
                is ScanScripts.Target.Address -> {
                    if (UrlPolicy.isAllowed(target.url, profile)) {
                        scanQueue.navigationRequested()
                        webView.loadUrl(target.url)
                    } else {
                        toast(withCode(getString(R.string.scan_target_not_allowed, target.url), ErrorCodes.SCAN_TARGET_NOT_ALLOWED))
                    }
                    scanQueue.delivered(ScanQueue.Outcome.DONE)
                }
            }
            return
        }
        val terminator = pagePolicy.terminator ?: profile.scanner.terminator
        val queue = profile.scanner.queue
        // waitForFieldClear: the next scan must not be appended while the page still has this one in the field.
        val mark = queue.enabled && queue.waitForFieldClear && terminator != ScanTerminator.NONE
        webView.requestFocus()
        webView.evaluateJavascript(ScanScripts.deliver(scan, profile.scanner.injectIntoFocusedField, dispatch = !retry, markInsert = mark)) { value ->
            val delivery = ScanScripts.parseDelivery(value)
            when (delivery.result) {
                "inserted" -> {
                    val keysDone = sendTerminator(terminator)
                    if (keysDone == 0L) {
                        scanQueue.delivered(ScanQueue.Outcome.DONE, delivery.busy)
                    } else {
                        webView.postDelayed({ scanQueue.delivered(ScanQueue.Outcome.SUBMITTED, delivery.busy) }, keysDone)
                    }
                }
                "nofield" -> scanQueue.delivered(ScanQueue.Outcome.NO_FIELD, delivery.busy)
                "pending" -> scanQueue.delivered(ScanQueue.Outcome.FIELD_NOT_CLEARED, delivery.busy)
                else -> scanQueue.delivered(ScanQueue.Outcome.DONE, delivery.busy)
            }
        }
    }

    /** Presses the terminator keys one after another; returns when the last one is pressed (ms from now). */
    private fun sendTerminator(terminator: ScanTerminator): Long {
        val keys = when (terminator) {
            ScanTerminator.NONE -> emptyList()
            ScanTerminator.TAB -> listOf(KeyEvent.KEYCODE_TAB)
            ScanTerminator.ENTER -> listOf(KeyEvent.KEYCODE_ENTER)
            ScanTerminator.TAB_ENTER -> listOf(KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_ENTER)
            ScanTerminator.ENTER_TAB -> listOf(KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_TAB)
        }
        keys.forEachIndexed { index, code ->
            webView.postDelayed({ keyboard.pressKey(code) }, KEY_DELAY_MS * (index + 1))
        }
        return KEY_DELAY_MS * keys.size
    }

    /** Scans the queue could not deliver: error tone and a message with the value, never silently. */
    private fun scansDropped(scans: List<ScanResult>, reason: ScanQueue.DropReason) {
        if (scans.isEmpty()) return
        Log.w(TAG, "${scans.size} scan(s) discarded: $reason")
        val (why, code) = when (reason) {
            ScanQueue.DropReason.FULL -> R.string.scan_drop_full to ErrorCodes.SCAN_QUEUE_FULL
            ScanQueue.DropReason.TIMEOUT -> R.string.scan_drop_timeout to ErrorCodes.SCAN_QUEUE_TIMEOUT
            ScanQueue.DropReason.PAGE_LEFT -> R.string.scan_drop_page_left to ErrorCodes.SCAN_QUEUE_PAGE_LEFT
            ScanQueue.DropReason.CLOSED -> R.string.scan_drop_closed to ErrorCodes.SCAN_QUEUE_CLOSED
        }
        scansDropped(scans, why, code)
    }

    private fun scansDropped(scans: List<ScanResult>, @StringRes why: Int, code: String) {
        sounds.play(profile.sounds.error)
        val text = if (scans.size == 1) {
            val value = scans.first().data.let { if (it.length > MAX_SHOWN_SCAN) it.take(MAX_SHOWN_SCAN - 1) + "…" else it }
            getString(R.string.scan_discarded_single, value, getString(why))
        } else {
            resources.getQuantityString(R.plurals.scan_discarded_multiple, scans.size, scans.size, getString(why))
        }
        // Application context: the message also has to show when the session is closing.
        Toast.makeText(applicationContext, withCode(text, code), Toast.LENGTH_LONG).show()
    }

    /** Small number on the scan button while scans wait (toolbar only; pages ask `scanner.status()`). */
    private fun showPending(pending: Int) {
        scanPendingView.text = String.format(Locale.getDefault(), "%d", pending)
        scanPendingView.isVisible = pending > 0 && scanButton.isVisible
        scanButton.contentDescription = if (pending > 0) {
            getString(R.string.message_with_code, getString(R.string.action_scan), resources.getQuantityString(R.plurals.scan_pending, pending, pending))
        } else {
            getString(R.string.action_scan)
        }
    }

    /** Whether scans may go to the page at [url]: not to error pages or addresses outside the allow list. */
    private fun acceptsScans(url: String) = !url.startsWith(StatusPage.BASE_URL) && UrlPolicy.isAllowed(url, profile)

    /**
     * Meta tags of the page; the first time per page load the queue also learns that the page is
     * there. Runs at `DOMContentLoaded` ([watchDocument]) and again at `onPageFinished`.
     */
    private fun collectPagePolicy(generation: Int, url: String) {
        webView.evaluateJavascript(ScanScripts.COLLECT_META_TAGS) { result ->
            if (generation != pageGeneration) return@evaluateJavascript
            pagePolicy = PagePolicy.fromMetaTags(ScanScripts.parseMetaTags(result))
            pagePolicy.scannerEnabled?.let { scannerWanted = it }
            updateScannerState()
            if (loadedGeneration != generation) {
                loadedGeneration = generation
                scanQueue.pageLoaded(acceptsScans(url))
            }
        }
    }

    /**
     * `onPageFinished` waits for every image and slow sub-resource; scans can go to the page once its
     * `DOMContentLoaded` handlers ran. Only when no injection or bridge script is still added at
     * `onPageFinished` – otherwise that is the moment the page is complete.
     */
    private fun watchDocument(generation: Int, url: String) {
        val scriptsAtPageFinished = pageLoadedScript != null ||
            (!injectionsAtDocumentStart && documentStartScript != null) ||
            (bridge != null && !bridgeAtDocumentStart)
        if (scriptsAtPageFinished || generation != pageGeneration) return
        webView.evaluateJavascript(ScanScripts.DOCUMENT_READY) { result ->
            if (generation != pageGeneration || loadedGeneration == generation) return@evaluateJavascript
            if (result == "true") {
                collectPagePolicy(generation, url)
            } else {
                webView.postDelayed({ watchDocument(generation, url) }, DOCUMENT_POLL_MS)
            }
        }
    }

    private inner class QueueHost : ScanQueue.Host<ScanResult> {
        override fun deliver(scan: ScanResult, retry: Boolean) = deliverScan(scan, retry)

        override fun dropped(scans: List<ScanResult>, reason: ScanQueue.DropReason) = scansDropped(scans, reason)

        override fun wakeUpIn(delayMs: Long) {
            mainHandler.removeCallbacks(queuePump)
            if (delayMs >= 0) mainHandler.postDelayed(queuePump, delayMs)
        }

        override fun pendingChanged(pending: Int) = showPending(pending)
    }

    // endregion

    // region menu & exit

    @VisibleForTesting
    internal fun showMenu() {
        val config = ConfigStore.get(this).config
        val actions = buildList {
            add(ActionSheet.Action(getString(R.string.action_home), R.drawable.ic_home) { loadStart() })
            add(ActionSheet.Action(getString(R.string.action_reload), R.drawable.ic_refresh) { reloadPage() })
            add(ActionSheet.Action(getString(R.string.action_clear_cache), R.drawable.ic_delete) { clearCacheAndReload() })
            add(ActionSheet.Action(getString(R.string.action_forward), R.drawable.ic_forward, enabled = webView.canGoForward()) { webView.goForward() })
            add(ActionSheet.Action(getString(R.string.action_scanner), R.drawable.ic_scan, active = scannerWanted) { setScannerEnabledByPage(!scannerWanted) })
            if (ocrAvailable && scannerWanted) {
                add(ActionSheet.Action(getString(R.string.action_ocr), R.drawable.ic_title) { startOcr() })
            }
            if (keyboard.softKeyboardAvailable) {
                add(ActionSheet.Action(getString(R.string.action_keyboard), R.drawable.ic_keyboard) { keyboard.toggleSoftKeyboard() })
            }
            if (config.profiles.size > 1 && !config.global.hideExit) {
                add(ActionSheet.Action(getString(R.string.action_profiles), R.drawable.ic_swap) { finish() })
            }
            add(ActionSheet.Action(getString(R.string.action_settings), R.drawable.ic_settings) {
                Dialogs.requireAdmin(this@BrowserActivity) { startActivity(Intent(this@BrowserActivity, AdminActivity::class.java)) }
            })
            if (!config.global.hideExit) {
                add(ActionSheet.Action(getString(R.string.action_exit), R.drawable.ic_power) {
                    Dialogs.requirePassword(this@BrowserActivity, config.global.exitPasswordHash, getString(R.string.exit_password), ::exitApp)
                })
            }
        }
        ActionSheet(this).show(profile.name, subtitleView.text.toString(), brandColor, actions)
    }

    /** Empties the WebView cache and reloads; cookies and web storage stay, so logins survive. */
    private fun clearCacheAndReload() {
        webView.clearCache(true)
        reloadPage()
    }

    private fun exitApp() {
        val activityManager = getSystemService(ActivityManager::class.java)
        if (activityManager.lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE) {
            runCatching { stopLockTask() }
        }
        MainActivity.onExit()
        finishAffinity()
    }

    // endregion

    /** [reload]: when the page is loaded again without being asked; `errorPages.autoRetry` limits it. */
    private fun showStatus(title: String, message: String, url: String?, code: String, reload: Reload = Reload.NEVER) {
        failedUrl = url
        if (!pageRetry.loading) sounds.play(profile.sounds.error)
        val untilItAnswers = reload == Reload.WHEN_SERVER_ANSWERS && profile.errorPages.autoRetry
        pageRetry.failed(if (untilItAnswers || reload == Reload.NEVER) reload else Reload.WHEN_NETWORK_RETURNS)
        val html = StatusPage.render(
            this, config.content(profile.errorPages.template), title, message, url, "#%06X".format(0xFFFFFF and brandColor), code,
            auto = if (untilItAnswers) getString(R.string.error_auto_retry) else "",
        )
        // History entry under BASE_URL, so back navigation recognises and skips it.
        webView.loadDataWithBaseURL(StatusPage.BASE_URL, html, "text/html", "utf-8", StatusPage.BASE_URL)
    }

    private fun download(url: String, userAgent: String?, contentDisposition: String?, mimeType: String?) {
        when (DownloadPolicy.check(url, profile)) {
            DownloadPolicy.Decision.START -> Unit
            DownloadPolicy.Decision.DISABLED -> {
                toast(withCode(getString(R.string.downloads_disabled), ErrorCodes.DOWNLOADS_DISABLED))
                return
            }
            DownloadPolicy.Decision.UNSUPPORTED -> {
                toast(withCode(getString(R.string.download_unsupported), ErrorCodes.DOWNLOAD_UNSUPPORTED))
                return
            }
            DownloadPolicy.Decision.NOT_ALLOWED -> {
                // Before the request is built: no cookies and no request go to a host outside the allow list.
                toast(withCode(getString(R.string.download_not_allowed, UrlPolicy.hostOf(url) ?: url), ErrorCodes.DOWNLOAD_NOT_ALLOWED))
                sounds.play(profile.sounds.error)
                return
            }
        }
        val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
        val request = DownloadManager.Request(url.toUri())
            .setTitle(fileName)
            .setMimeType(mimeType)
            .addRequestHeader("User-Agent", userAgent ?: webView.settings.userAgentString)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS, fileName)
        CookieManager.getInstance().getCookie(url)?.let { request.addRequestHeader("Cookie", it) }
        getSystemService(DownloadManager::class.java).enqueue(request)
        toast(getString(R.string.download_started, fileName))
    }

    private fun chooseClientCertificate(request: ClientCertRequest) {
        val key = "${request.host}:${request.port}"
        clientCertAliases[key]?.let {
            proceedWithAlias(request, it)
            return
        }
        pageRetry.stop() // the server answers, now somebody has to
        KeyChain.choosePrivateKeyAlias(
            this,
            { alias ->
                if (alias == null) {
                    request.cancel()
                } else {
                    clientCertAliases[key] = alias
                    proceedWithAlias(request, alias)
                }
            },
            request.keyTypes,
            request.principals,
            request.host,
            request.port,
            null,
        )
    }

    private fun proceedWithAlias(request: ClientCertRequest, alias: String) = thread(name = "client-cert") {
        try {
            val key = KeyChain.getPrivateKey(this, alias)
            val chain = KeyChain.getCertificateChain(this, alias)
            if (key != null && chain != null) request.proceed(key, chain) else request.cancel()
        } catch (e: Exception) {
            Log.e(TAG, "Client certificate $alias unavailable", e)
            request.cancel()
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private fun withCode(message: String, code: String) = getString(R.string.message_with_code, message, code)

    private inner class Client : WebViewClient() {

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            // shouldOverrideUrlLoading is not called for POST (form submit): stop those here, before they
            // reach the server. A 204 response makes the WebView stay on the current page.
            val web = request.url.scheme == "http" || request.url.scheme == "https" // not the data: URL of the error page
            if (request.isForMainFrame && web && !UrlPolicy.isAllowed(request.url.toString(), profile)) {
                view.post { blocked(request.url) }
                return WebResourceResponse("text/plain", "utf-8", 204, "No Content", emptyMap(), null)
            }
            if (request.isForMainFrame && web) navigationUrl = request.url.toString()
            // The earliest sign of a new page (a form sent with Enter, too): onPageStarted only follows
            // once the server has answered. Called on a background thread.
            if (request.isForMainFrame) {
                view.post {
                    scanQueue.navigationRequested()
                    if (web) leavesErrorPage(request.url.toString())
                }
            }
            return assetLoader.shouldInterceptRequest(request.url)
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            if (url == StatusPage.RETRY_URL || url in StatusPage.LEGACY_RETRY_URLS) {
                // Only the button of the error page: a frame of any page could otherwise reload it without end.
                if (request.isForMainFrame && statusPageShown()) loadFailedPage()
                return true
            }
            if (!request.isForMainFrame) return false
            if (UrlPolicy.isAllowed(url, profile)) {
                navigationUrl = url // also redirects, which shouldInterceptRequest does not see
                return false
            }
            blocked(request.url)
            return true
        }

        /** "Back" or a link in an own template: the page it leads to may be slow, and the one that failed must not get in its way. */
        private fun leavesErrorPage(url: String) {
            if (!pageRetry.loading && url.substringBefore('#') != failedUrl?.substringBefore('#')) pageRetry.stop()
        }

        private fun blocked(url: Uri) {
            toast(withCode(getString(R.string.page_not_allowed, UrlPolicy.describeBlocked(url.toString(), profile)), ErrorCodes.PAGE_NOT_ALLOWED))
            sounds.play(profile.sounds.error)
            scanQueue.navigationBlocked()
        }

        /**
         * The last check against the allow list, for the one way past the others: a form answered with 307 or 308
         * is sent on by the WebView without asking – no shouldOverrideUrlLoading, and shouldInterceptRequest only
         * sees the first address. The other host has the form data by then; its page is replaced by the error page.
         * Not by the page before: that may send the form by itself (sign-on through another host), without end.
         */
        private fun leaveForeignPage(view: WebView, url: String) {
            view.stopLoading()
            // A new document is there: callbacks of the page before are void, and scans wait for the page that follows.
            pagePolicy = PagePolicy.NONE
            pageGeneration++
            scanQueue.navigationBlocked()
            scanQueue.navigationRequested()
            val message = getString(R.string.page_not_allowed, UrlPolicy.describeBlocked(url, profile))
            showStatus(getString(R.string.error_load_title), message, profile.startUrl, ErrorCodes.PAGE_NOT_ALLOWED)
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            if (isForeign(url)) {
                leaveForeignPage(view, url)
                return
            }
            pagePolicy = PagePolicy.NONE
            pageGeneration++
            // First, so that scans the page before had switched off are not let through to it.
            scanQueue.pageStarted()
            scannerWanted = profile.scanner.enabled
            updateScannerState()
            watchDocument(pageGeneration, url)
            keyboard.onPageStarted()
            progress.isVisible = true
            if (!url.startsWith(StatusPage.BASE_URL)) showAddress(url)
            updateNavigation()
        }

        override fun onPageFinished(view: WebView, url: String) {
            progress.isVisible = false
            pageRetry.pageFinished(withoutPage = !isStatusUrl(url) && statusPageShown())
            if (isForeign(url)) return // on the way out, no injections for it
            titleView.text = view.title?.takeIf { it.isNotBlank() && !it.startsWith("data:") } ?: url
            updateNavigation()
            if (bridge != null && !bridgeAtDocumentStart && UrlPolicy.isBridgeOrigin(url, profile)) {
                view.evaluateJavascript(bridgeScript, null)
            }
            if (!url.startsWith(StatusPage.BASE_URL)) {
                if (!injectionsAtDocumentStart) documentStartScript?.let { view.evaluateJavascript(it, null) }
                pageLoadedScript?.let { view.evaluateJavascript(it, null) }
            }
            keyboard.onPageFinished()
            collectPagePolicy(pageGeneration, url)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            // A navigation stopped in shouldInterceptRequest (not allowed) stays on the current page.
            if (!UrlPolicy.isAllowed(request.url.toString(), profile)) return
            val (title, message, code) = when (error.errorCode) {
                ERROR_HOST_LOOKUP -> Triple(R.string.error_host_title, R.string.error_host_message, ErrorCodes.HOST_NOT_FOUND)
                ERROR_CONNECT -> Triple(R.string.error_connect_title, R.string.error_connect_message, ErrorCodes.NO_CONNECTION)
                ERROR_TIMEOUT -> Triple(R.string.error_timeout_title, R.string.error_timeout_message, ErrorCodes.TIMEOUT)
                ERROR_FAILED_SSL_HANDSHAKE -> Triple(R.string.error_ssl_title, R.string.error_ssl_message, ErrorCodes.SSL_HANDSHAKE)
                else -> Triple(R.string.error_load_title, R.string.error_load_message, ErrorCodes.PAGE_NOT_AVAILABLE)
            }
            // The WebView's technical reason (net::ERR_…) stays untranslated, in brackets.
            val detail = error.description?.toString()?.takeIf { it.isNotBlank() }
            val text = detail?.let { getString(R.string.message_with_code, getString(message), it) } ?: getString(message)
            showStatus(getString(title), text, request.url.toString(), code, NetworkRetry.afterError(error.errorCode))
        }

        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
            if (!request.isForMainFrame || errorResponse.statusCode < 400) return
            if (isForeign(request.url.toString())) return
            // After a restart a server often takes connections before its application is there. Nobody asked for
            // this answer, so the error page stays and goes on trying, also without showHttpErrors.
            val startingUp = pageRetry.loading && NetworkRetry.isStartingUp(errorResponse.statusCode)
            if (!profile.errorPages.showHttpErrors && !startingUp) return
            val reason = errorResponse.reasonPhrase?.takeIf { it.isNotBlank() }
            val message = getString(R.string.error_http_message)
            showStatus(
                getString(R.string.error_http_title, errorResponse.statusCode),
                reason?.let { getString(R.string.message_with_code, message, it) } ?: message,
                request.url.toString(),
                ErrorCodes.HTTP_ERROR,
                if (startingUp) Reload.WHEN_SERVER_ANSWERS else Reload.NEVER,
            )
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            val verdict = configuredTrust(error)
            if (verdict == CustomTrust.Verdict.TRUSTED) {
                Log.i(TAG, "Certificate of ${UrlPolicy.hostOf(error.url)} accepted by global.trustedCertificates")
                handler.proceed()
                return
            }
            handler.cancel()
            if (!CertificateErrorScope.concernsPage(error.url, navigationUrl)) {
                // An image, script or frame from another server: it is not loaded, the page stays.
                Log.w(TAG, "Certificate error of an embedded resource (${UrlPolicy.hostOf(error.url)}), resource not loaded")
                return
            }
            val reason = when (error.primaryError) {
                SslError.SSL_UNTRUSTED ->
                    if (verdict == CustomTrust.Verdict.WRONG_HOST) R.string.error_cert_mismatch else R.string.error_cert_untrusted
                SslError.SSL_EXPIRED -> R.string.error_cert_expired
                SslError.SSL_NOTYETVALID -> R.string.error_cert_not_yet_valid
                SslError.SSL_IDMISMATCH -> R.string.error_cert_mismatch
                SslError.SSL_DATE_INVALID -> R.string.error_cert_date
                else -> R.string.error_cert_invalid
            }
            showStatus(
                getString(R.string.error_ssl_title),
                getString(R.string.error_cert_message, getString(reason)),
                // Not error.url: that can be a picture of the page, and "Try again" would open the picture.
                navigationUrl ?: error.url,
                ErrorCodes.CERTIFICATE,
            )
        }

        override fun onReceivedHttpAuthRequest(view: WebView, handler: HttpAuthHandler, host: String, realm: String?) {
            if (!HttpAuthPolicy.mayAsk(host, profile)) {
                // An embedded resource of a host outside the allow list: no dialog, the resource gets its 401.
                Log.w(TAG, "Sign-in request of a host outside the allow list refused")
                handler.cancel()
                return
            }
            pageRetry.stop() // the server answers, now somebody has to; another try would bring up another dialog
            Dialogs.credentials(this@BrowserActivity, host) { credentials ->
                if (credentials == null) handler.cancel() else handler.proceed(credentials.first, credentials.second)
            }
        }

        override fun onReceivedClientCertRequest(view: WebView, request: ClientCertRequest) {
            if (HttpAuthPolicy.mayAsk(request.host, profile)) {
                chooseClientCertificate(request)
            } else {
                Log.w(TAG, "Client certificate request of a host outside the allow list refused")
                request.cancel()
            }
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            Log.e(TAG, "WebView renderer gone (crash=${detail.didCrash()}), restarting session")
            startAgain()
            finish()
            return true
        }
    }

    private inner class Chrome : WebChromeClient() {

        override fun onProgressChanged(view: WebView, newProgress: Int) {
            progress.setProgressCompat(newProgress, true)
        }

        override fun onReceivedTitle(view: WebView, title: String?) {
            if (!title.isNullOrBlank()) titleView.text = title
        }

        /** `true`: done with it. Otherwise the WebView writes the message to Logcat, with whatever a page logs. */
        override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean = !BuildConfig.DEBUG

        override fun onShowFileChooser(
            webView: WebView,
            filePathCallback: ValueCallback<Array<Uri>>,
            fileChooserParams: FileChooserParams,
        ): Boolean {
            if (!profile.allowFileUpload) {
                toast(withCode(getString(R.string.file_upload_disabled), ErrorCodes.FILE_UPLOAD_DISABLED))
                return false
            }
            fileChooserCallback?.onReceiveValue(null)
            fileChooserCallback = filePathCallback
            return try {
                fileChooser.launch(fileChooserParams.createIntent())
                true
            } catch (_: ActivityNotFoundException) {
                fileChooserCallback = null
                toast(withCode(getString(R.string.file_chooser_missing), ErrorCodes.FILE_CHOOSER_MISSING))
                false
            }
        }

        override fun onPermissionRequest(request: PermissionRequest) {
            val wantsCamera = PermissionRequest.RESOURCE_VIDEO_CAPTURE in request.resources
            if (!wantsCamera || !UrlPolicy.mayUseCamera(request.origin.toString(), profile)) {
                request.deny()
                return
            }
            if (ContextCompat.checkSelfPermission(this@BrowserActivity, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                request.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
            } else {
                pendingPermission?.deny()
                pendingPermission = request
                cameraPermission.launch(Manifest.permission.CAMERA)
            }
        }

        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
            callback.invoke(origin, false, false)
        }
    }

    companion object {
        const val EXTRA_PROFILE_ID = "profile_id"
        private const val TAG = "BrowserActivity"
        private const val STATE_FAILED_URL = "failed_url"
        private const val STATE_LAST_USE = "last_use"

        /** This session starts because nobody has used the one before (`idle`). */
        @VisibleForTesting
        internal const val EXTRA_IDLE_RESET = "idle_reset"

        /** This session is the one before, started again ([startAgain]). */
        private const val EXTRA_GOES_ON = "goes_on"

        /** "Back" this often within this time opens the menu, whatever the page does with it. */
        private const val BACK_PRESSES_FOR_MENU = 5
        private const val BACK_PRESSES_WINDOW_MS = 3_000L
        private const val KEY_DELAY_MS = 50L
        private const val DOCUMENT_POLL_MS = 100L
        private const val MAX_SHOWN_SCAN = 40
    }
}
