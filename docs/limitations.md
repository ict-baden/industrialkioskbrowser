[← README](../README.md)

# Limitations

- [Test scope](#test-scope)
- [Security trade-offs for intranets](#security-trade-offs-for-intranets)
- [Navigation and kiosk](#navigation-and-kiosk)
- [Languages](#languages)
- [Releases and updates](#releases-and-updates)

## Test scope

| What | Status |
|---|---|
| Zebra devices with DataWedge | Supported through the DataWedge intent API. Earlier versions were checked on a Zebra device with Android 15; what is new in 1.1.0 only on the emulator before its release |
| Honeywell (Data Collection Service) | **Untested on hardware** – implemented from the documented intent API, the barcode types from the symbology chart of the Honeywell user guides |
| Other Android devices | Run as a kiosk browser; barcodes are read with the camera (since 0.8.0) or come from a scanner app that sends the generic broadcast |
| Scanning with the camera | Settings, aiming and the text after the scan in unit tests; no documented test on a device |
| Text recognition, NFC tags | Tried on a Zebra device when they were added (0.8.0), otherwise unit tests |
| SOTI MobiControl, Intune, Workspace ONE | Managed configuration follows the Android standard; not tested against each EMM |
| Android 8–10 | Only in unit tests (Robolectric), not on a device |
| Fast scanning | With the scan queue (since 0.9.0) on a Zebra device with Android 15: 200 scan broadcasts without a pause, about 20 a second, all saved in order with `maxPending: 200` ([Testing the scan queue](testing-scan-queue.md#measured)). Not measured with the scan engine itself. Before that on an emulator, 0.7.0: [Scan stress test](testing-scan-stress.md) |

Everything else is covered by unit tests (`./gradlew testDebugUnitTest`): configuration format and
examples, URL policy, scan delivery, provisioning rules, back navigation, store texts.

## Security trade-offs for intranets

These are deliberate, because many warehouse and production web apps run in an intranet:

- **Plain HTTP is allowed** and **user-installed CA certificates are trusted** (the EMM installs
  company CAs into the user store), as are the CAs and pinned certificates in
  `global.trustedCertificates`. On an untrusted network an attacker could change HTTP pages.
  Use HTTPS wherever possible. An `allowList` entry written as a plain host (`wms.example.com`)
  allows `http` and `https` on every port; write `https://wms.example.com` to refuse plain HTTP
  for that host ([`allowList` entries](configuration.md#allowlist-entries)).
- **The JavaScript API (`window.IndustrialKioskBrowser`) is also offered to `http://` pages** of the allowed hosts.
  It can only beep, vibrate, show a toast, report device and scanner information and switch the
  scanner – no files, no configuration, no navigation outside the allow list.
- **An empty `allowList` allows every host.** Then the JavaScript API is limited to the host of
  the start URL. Set an allow list on kiosk devices.
- **The allow list applies to the page, not to what the page embeds.** Images, scripts and frames
  from other hosts are loaded. They cannot open the sign-in dialog for HTTP authentication, though:
  with an allow list only allowed hosts may ask for a user name and password or, since 1.1.0, for a
  client certificate. Without one every embedded host can – check the host name the dialog shows.
- **A form that an allowed server forwards to another host has been sent when the app notices.** The
  WebView follows an answer with HTTP 307 or 308 to a form (POST) without asking. The app replaces the
  page of the other host with the error page `IKB-0010`, but that host has received the form data. The
  WebView offers no way to prevent this.
- **The camera is offered to the allowed hosts without asking each time.** Android asks once whether
  the app may use the camera (or the EMM grants it). After that a page on a host of the `allowList` – or,
  without a list, on the host of the start URL and its subdomains – gets it without a further question;
  every other page is refused.
- **Scan broadcasts can be sent by any app.** DataWedge is a separate app, so the scan receiver
  has to be open to other apps; the same applies to the generic `<package>.action.BARCODE`
  broadcast, which is therefore off on Zebra and Honeywell devices by default
  (`scanner.genericIntent`).
- **Configuration from other apps** (`INSTALL_CONFIG`, file in the app folder) needs the admin
  password once one is set. On an EMM-managed device **without** admin password every app may
  send a configuration – always set one ([Deployment](deployment.md)).
- **Clearing on start or after a time without use does not reach everything on an old WebView.** Service
  workers and their caches need `clearCacheOnStart` **and** `clearCookiesOnStart`, or `idle.clearData`, and
  Android System WebView 133 or newer (tested with 162; 124 leaves them). The same goes for a sign-in through the dialog
  of the browser (HTTP authentication): with 124 the next user is still signed in after a reset, until Android
  ends the process of the app (restart of the device, *Force stop*); with 162 the dialog comes back. On shared
  devices keep the WebView up to date.
- **Google Safe Browsing** of the Android System WebView stays on ([Data and privacy](data-and-privacy.md)).

## Scanner

- **The characters of a scan are no key presses.** The text is inserted into the field in one piece (`input` and
  `change` events), only the terminator is a key. A page that collects the characters in `keydown` handlers of its own
  gets the terminator at most; it has to use the [scan event](web-integration.md#scan-event).
- **Scans are also typed into password fields**, followed by the terminator – like a hardware
  scanner in keyboard mode. That is intended: signing in with a badge barcode needs it. A page that
  does not want it calls `preventDefault()` on the scan event while a password field has the focus
  ([What happens on a scan](web-integration.md#what-happens-on-a-scan)).

## Navigation and kiosk

- Lock task (real kiosk) needs a device owner, i.e. an EMM in *dedicated device* mode. Without it
  `hideExit` only hides the exit; the Android home and recents buttons still work.
- Pages that open new windows (`target="_blank"`, `window.open`) stay in the same view.
- **Pages that handle "back" themselves** can add a history entry with every press, so the back key alone
  never reaches the menu. Five times back within three seconds opens it on every page.
- **Android 12 and later show "Viewing full screen" once** when a profile with `kiosk.immersive`
  goes full screen for the first time on a device. The hint is Android's, lies above the page and
  stays until someone taps *Got it*; the back key does not close it. On a newly provisioned device
  either confirm it once, or let the EMM or the staging script switch it off before the first start
  (`adb shell settings put secure immersive_mode_confirmations confirmed`). According to the
  Android source it is not shown in lock task mode; not yet confirmed on a device.
- **After a connection error the page reloads by itself once the server can be reached again** (since
  1.1.0, before only when the network of the device came back). While the error page is on screen the app
  checks whether the server takes a connection – with pauses of 5, 10, 20 and 40 seconds, then every minute – and
  loads the page only then; a new network starts this over. Behind a proxy it cannot check and loads the
  page itself, at most once a minute.
  - Certificate and HTTP errors never reload by themselves, nor does an address that is wrong in itself (a
    redirect loop, for example). One exception: when such a retry is answered with
    502, 503 or 504, because the application behind the server is still starting, the error page stays
    and keeps trying – also without `showHttpErrors`.
  - Every other answer ends it, also one that is no page: a download starts once, a sign-in dialog or the question for
    a client certificate appears once, an answer without content (HTTP 204) is not asked for again. The error page
    then stays until someone moves on; *Try again* asks once more. When the server takes the connection but does not
    answer, the page is requested a second time after five minutes, then only by a tap, a new network or when the
    device is switched on again.
  - The page is requested as with *Try again*: when the connection broke while a form was being sent, its
    address is loaded without the form data. The form is not sent a second time; whether the server had
    received it before, only the web app can tell.
  - `errorPages.autoRetry: false` switches it off; then only a new network reloads the page, once.
- An embedded resource (image, script, frame) from another server with an invalid certificate is not
  loaded; the page itself stays. Only a certificate error of the page, or of a resource from the same
  scheme, host and port, shows the error page `IKB-0007`.
- The menu that appears when text is selected only offers cut, copy, paste and select all. *Share*,
  *Web search* and the text actions of other apps (translate, assistant) are removed, because each
  of them opens another app.
- Downloads go to the app folder and need `allowDownloads`; `blob:` downloads are not supported.
  With an `allowList` only files from allowed hosts are downloaded (`IKB-0014`). The check looks at
  the address the page offers: a redirect answered by an allowed host is followed by Android's
  DownloadManager without a second check.
- `allowDownloads` is on by default. The notification of a finished download can open the file in
  another app when the device is not in lock task mode – switch downloads off on kiosk devices
  that do not need them.
- Some features (document-start injections, JavaScript API) need a recent Android System WebView;
  on old WebViews injections run after the page has loaded, and the API is missing.

## Languages

The user interface is available in English and German. **Spanish, French and Chinese are machine
translations** and are marked as such in *Settings → Language*; a review by native speakers is
still pending. The documentation is in English.

## Releases and updates

- Changes that alter how an existing configuration behaves are marked **Behaviour change** in the
  [changelog](../CHANGELOG.md); read it before rolling out a new version.
- **Renamed in 0.7.0:** Industrial Kiosk Browser was called *Pforte* (0.6.x) and *EnterpriseBrowser* (up to 0.5.0)
  before. The package name changed from `de.ictbaden.pforte` and `de.ictbaden.enterprisebrowser` to
  `de.ictbaden.industrialkioskbrowser`, so Android treats it as a new app:
  there is no in-place update, and the old app keeps its data until it is uninstalled. See
  [Deployment](deployment.md) for the switch.
- Release APKs, the App Bundle for Google Play and the rolling `latest` build of `main` are signed by the CI
  with the same release key, so updates install over each other. Fingerprint and how to check a download:
  [Deployment](deployment.md#updates-and-signing).
- The app does not update itself; updates come from the EMM or Google Play.
