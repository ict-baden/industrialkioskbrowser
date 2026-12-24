# Changelog

## Unreleased

## [1.1.0] – 2026-12-24

Version 1.1.0: a reset for devices several people share, error pages that reload by themselves and an allow list for the
simple mode of the managed configuration, along with many fixes. The update keeps the configuration of the device. What
behaves differently than in 1.0.1 is marked **Behaviour change** below; check these four first:

- A server with a certificate of your own CA (`global.trustedCertificates`) is only accepted under the host names and IP
  addresses in that certificate.
- In a profile without `allowList` only pages on the host of the start URL and its subdomains get the camera.
- After a connection error the page reloads by itself (`errorPages.autoRetry`).
- After *Exit* a profile with `launchOnStartup` opens again with the next start of the app.

### Security

- **Own CA: certificates only count for their own host.** With a company CA in `global.trustedCertificates` the
  browser accepted a certificate of that CA for every address. The WebView reports only the most serious problem of a
  certificate – the unknown CA – and not that the host name is wrong as well. Whoever had one server certificate of the
  company could therefore pass for any other https site in a network under their control. The app now compares the host
  with the certificate itself. A listed certificate that is not a CA no longer vouches for others, only for itself.
  **Behaviour change:** servers whose certificate does not contain the host name or IP address of the URL in
  `subjectAltName` (or only in the common name) are refused with `IKB-0007`. Pinned certificates (`sha256:`) are
  accepted as before, whatever name and dates they contain. See [Own CA certificates](docs/configuration.md#own-ca-certificates).
- **An `allowList` of the wrong type no longer opens the browser for every host.** `"allowList": "wms.example.com"`
  (text instead of an array) was taken for an empty list. **Behaviour change:** such a text is now read as a list of
  hosts separated by commas, so the restriction applies; any other type, and `profiles` or `injections` that are not
  arrays, are refused with the name of the field. A device that has already applied such a configuration keeps the open
  list until the configuration is changed or sent again; check the *Allowed hosts* of the profile.
- **Refused configuration files do not leave the admin password behind.** A file with a plain `adminPassword` was only
  deleted after a successful import; a refused one (invalid, wrong password) stayed readable for other apps.
  **Behaviour change:** it is now deleted in both cases, also when only `exitPassword` is in plain text, and the error
  in the settings says so. Files in `/enterprise/usr/` with `adminPasswordHash` still stay, for the time after an
  enterprise reset. See [Deployment](docs/deployment.md#configuration-file).
- **Forms forwarded to a host outside the allow list.** An allowed server that answers a form with HTTP 307 or 308 could
  bring up the page of any other host. The browser now replaces that page with the error page `IKB-0010`. The form data
  has already been sent by then, which the WebView gives no way to prevent ([Limitations](docs/limitations.md)).
  **Behaviour change:** if a sign-on works this way, its host has to be in the `allowList`.
- **Camera without an allow list.** Once the app had the camera permission, every web page got the camera without a
  question when the profile had no `allowList`. **Behaviour change:** without a list only pages on the host of the start
  URL and its subdomains get it; add the host to the `allowList` when the page with the camera is somewhere else.
- **Data of the session before:** `clearCacheOnStart` and `clearCookiesOnStart` left service workers and their caches
  (Cache Storage) on the device, with everything an offline-capable web app keeps there. With both switches on they are
  deleted, too, if the Android System WebView is version 133 or newer; older versions cannot do it
  ([Limitations](docs/limitations.md)). With `clearCookiesOnStart` the start page now waits until the cookies are gone.
- **Client certificates only for allowed hosts.** An image or frame of any host could bring up the certificate dialog
  of Android. **Behaviour change:** with an `allowList` only its hosts and the one of the start URL may ask, as for the
  sign-in dialog. Add the host if an embedded service needs a client certificate.
- **System log (Logcat):** release builds no longer write the console messages of the pages there, which can contain
  scans or tokens, nor the full address of a page with a certificate from `global.trustedCertificates`. Messages of
  service workers still appear, the app has no say in them.
- **No usage statistics to Google.** Whenever text recognition was opened, Google's ML Kit sent usage statistics to
  Google (device model, app version, duration, an identifier of the installation; no pictures, no text). The
  documentation said that the app cannot switch this off. It can: the part that sends them is no longer registered in
  the app, so they are discarded on the device, and what 1.0.x had not sent yet is deleted. The app also opts out of the
  diagnostic data of the Android System WebView. See [Data and privacy](docs/data-and-privacy.md#text-recognition-ml-kit).

### Added

- **Notes on a configuration:** unknown fields (`allowlist` – "did you mean allowList?"), unknown values the default
  stands in for, allow list entries that cannot be read and similar mistakes are listed in the import dialog, under
  *Settings → Configuration → Notes on the last configuration* and in the result text of `INSTALL_CONFIG`. They name the
  place, never the value.
- **New settings from an unchanged configuration:** when the app did not understand all of a managed configuration or
  configuration file, the next version applies it again. This works from 1.1.0 on, not for the update from 1.0.x. See
  [After an update of the app](docs/deployment.md#after-an-update-of-the-app).
- **Five times back opens the menu**, within three seconds and on every page. In a kiosk without toolbar the menu, and
  with it the settings, was out of reach when the web app handled "back" itself. **Behaviour change:** this also works
  with a `keyboard.backKey` of your own; settings and exit still ask for their passwords.
- **Reset after a time without use** for devices several people share: with `idle.minutes` the browser starts a new
  session with the start page when nobody has touched it, typed or scanned for that long, with `idle.clearData` also
  without cookies, cache and web storage. A countdown (`idle.warnSeconds`) warns before, and any use keeps the session;
  waiting scans and a page that calls `scanner.busy()` hold it. After a start of the app nobody knows who was there
  last, so with `idle.clearData` the first session starts without this data as well. Off by default. The template
  `examples/kiosk-single-app.json` has it on, with 10 minutes. See [Configuration](docs/configuration.md#idle).
- **Managed configuration: `allow_list`** limits the profile of the simple mode (`start_url`, `kiosk_mode`) to the
  hosts you name, separated by commas. So far that took the complete JSON configuration, and in a kiosk set up with the
  simple fields every link led to every host. Without the new key nothing changes. See
  [Deployment](docs/deployment.md#managed-configuration-all-emms).
- **Error pages reload by themselves.** After a connection error the page comes back as soon as the server can be reached
  again, for example after a restart of the server at night; so far every device waited for a tap unless its own network
  had been gone, and even then it tried only once. The app checks with a TCP connection without any data, first after 5
  seconds, later once a minute, and loads the page only when the server is there. The built-in error page says so; own
  templates can with `{{auto}}`. A download or a sign-in dialog is an answer as well and appears once. **Behaviour
  change:** this is on by default; `errorPages.autoRetry: false`, also in the profile settings, brings back the old
  behaviour. See [Limitations](docs/limitations.md#navigation-and-kiosk).
- **Messages for file fields:** tapping `<input type="file">` did nothing when `allowFileUpload` is off or the device has
  no app to choose files. It now shows `IKB-0015` or `IKB-0016`.
- **Proof of origin for the SBOM and the checksums** of a release, as there was for the APK and the App Bundle
  (`gh attestation verify <file> -R ict-baden/industrialkioskbrowser`).

### Changed

- **Behaviour change:** an import refuses regular expressions of injections that only Java knows (`\Q…\E`, `\A`,
  `\Z`, `\z`, `(?>…)`, possessive quantifiers, inline flags other than a leading `(?i)`): the page runs them as
  JavaScript, where they never worked. Stored configurations keep loading.

### Fixed

- **Settings that made the app forget everything:** the automatic text recognition without a pattern, or a sound
  `res:<name>` without this resource, could be saved in the profile settings. At the next start the app could not read
  its configuration and came up with the demo profile, without admin password and kiosk lock. The dialogs now refuse
  both, nothing is saved that cannot be read again, and a device that is already in this state gets its configuration
  back with the update, unless it has been configured again since.
- **Damaged configuration file:** when the stored configuration could not be read (an empty file, for example), the app
  started with the demo profile and no password, and the managed configuration did not come back because it counted as
  applied. The app now keeps a second copy, from its first start after the update on, and when neither can be read it
  applies the managed configuration and the configuration files again.
- `scanner.data.replace`: a `with` that refers to a group that does not exist (`$2`), or ends in `$` or a backslash,
  crashed the app with every matching scan. The import refuses it; if a device has it already, the scan is discarded
  with a message (`IKB-0044`).
- **One failing injection stopped all others** of the page, for example a regular expression with `(?i)`, which
  JavaScript does not know. A leading `(?i)` now works, and an injection that fails is only skipped itself.
- **The startup profile did not open when the configuration came after the first start of the app**, which is usual on a
  new device. It now opens as soon as the configuration arrives from the MDM, as a file or with `INSTALL_CONFIG`, while
  the profile list is in front. **Behaviour change:** after *Exit* it opens again with the next start of the app; before,
  the profile list appeared as long as Android kept the app in memory.
- **Scans in number and email fields** were appended to the content even when all of it was selected (`12345` became
  `1234567890`), and the next scan then waited until it was discarded. They replace it now, as in text fields.
- **Scans that were still waiting were typed into pages with the scanner switched off** (meta tag, `scanner.disable()`).
  They now wait until it is on again or the next page comes, at most `scanner.queue.timeoutMs` (`IKB-0041`).
- **Honeywell: rules by barcode type** (`scanner.data.rules[].symbologies`) never matched, and "EAN-13 only" discarded
  every scan. The type is now read from the identifiers of the Honeywell service. **Behaviour change:** rules that had no
  effect on these devices so far apply now. Written from the Honeywell documentation, not yet tested on a device. The
  generic broadcast understands AIM identifiers (`]E0`, `]C1`) as well.
- **A sound file the device cannot play** (`sounds.scanOk`, `sounds.error`) crashed the app with every scan; it is now
  skipped. A new sound of the same name and size is played instead of the old one.
- **Reloading on an error page:** *Reload* and *Clear cache* in the menu and the reload key only loaded the error page
  again; they now load the page that failed. After a change of the font size or language of the device the error page
  came back as a white page; it is now loaded again.
- **Domains with umlauts:** with `müller.example` in the start URL or the `allowList` the browser blocked its own start
  page, because the WebView reports `xn--mller-kva.example`. Both forms work now.
- **Certificate errors of embedded resources:** one on another port or scheme of the page's host replaced the whole page.
  It is now skipped like one from another host. *Try again* loads the page, not the resource that failed.
- **The camera import of a configuration was lost when the device was turned** while the camera was open.
- `ScannerNavigate`: relative targets failed with `IKB-0011` when the address of the current page contained `|`, `^`,
  `{`, `}`, `[` or `]`.
- NFC: a tag read while the scanner is off no longer beeps and vibrates as if it had been entered.
- An embedded frame could reload the page without end by calling the address of the *Try again* button.

### Docs

- [Deployment](docs/deployment.md#updates-and-signing) called the releases debug-signed and announced a reinstall. That
  was wrong: every release since 0.7.0 carries the same release key, updates keep the configuration. New: how to check
  a download (checksum, proof of origin, certificate).
- [Deployment](docs/deployment.md#broadcast-intent-stagenow-adb): the `adb` command for `INSTALL_CONFIG` was refused as
  `Invalid JSON`, because the shell of the device removed the quotes.
- [Web integration](docs/web-integration.md): pages that read a scan from `keydown` events do not see its characters and
  need the scan event; `scanner.status()` also returns `ocr`, `nfc` and `nfcOn`. The example in the README was no valid
  JavaScript.
- [Data and privacy](docs/data-and-privacy.md#what-is-stored-on-the-device): downloads are in the shared storage, where
  other apps with the storage permission can read them up to Android 10; the counters for wrong passwords were missing.
- [Limitations](docs/limitations.md#test-scope): what was tested on devices and what was not, brought up to date.
- Pictures of the menu, the error page and the profile settings show the current app.

## [1.0.1] – 2026-11-30

### Added

- **Menu item *Clear cache*** ([#64](https://github.com/ict-baden/industrialkioskbrowser/issues/64)): next to
  *Reload*, it empties the WebView cache and reloads the page. Cookies and logins stay. Helps when devices still show
  old scripts after a web app update, without restarting the app. No new configuration key.

### Docs

- **QR login** ([QR login](docs/qr-login.md)): sign in to a web app by scanning an encrypted QR code and entering a PIN.
  A JavaScript injection (`examples/qr-login/qr-login.js`, ready to use in `examples/qr-login.json`) takes the code out
  of the page, asks for the PIN, fills user name and password and signs in; the codes come from the generator on
  ict-baden.de. Needs an https login page. The document says plainly what a PIN alone protects and what not.
- [Web integration](docs/web-integration.md): the note on non-default ports described the state before 1.0.0. The
  JavaScript API is available there for the start URL and for allow list entries that name the port.
- [Limitations](docs/limitations.md) and README no longer call the app a 0.x version.
- [Testing the scan queue](docs/testing-scan-queue.md): what was measured on a device ([#19](https://github.com/ict-baden/industrialkioskbrowser/issues/19)).

## [1.0.0] – 2026-11-25

Version 1.0.0: the findings of the security review are fixed. Three of the fixes change behaviour for existing
configurations – allow list entries with a scheme or a port, downloads with an allow list, and configuration files
in `/enterprise/usr/`. Each is marked **Behaviour change** below.

### Security

- **Configuration files in `/enterprise/usr/` are no longer trusted** ([#28](https://github.com/ict-baden/industrialkioskbrowser/issues/28)):
  Zebra leaves the folder writable for every app (`drwxrwxrwx`, checked on Android 15), so any app could put a
  configuration there – with its own start URL and its own admin password. The file is now checked like the one in
  the app folder: once an admin password is set, it must contain it as `global.adminPassword`, it never replaces
  the password, and a file with a plain password is deleted after the import. **Behaviour change:** a staging job
  that updates the configuration through `/enterprise/usr/` has to add the current admin password to the file. The
  first provisioning (no password set yet) works as before. See [Deployment](docs/deployment.md).
- **Downloads respect the allow list** ([#32](https://github.com/ict-baden/industrialkioskbrowser/issues/32)):
  a page on an allowed host could start a download from any other host (`<a download>` and downloads started by
  script skip the navigation check). With an `allowList` the app now only downloads files from allowed hosts and
  the host of the start URL; anything else is refused with the new error code `IKB-0014` before a request or a
  cookie is sent. **Behaviour change:** profiles with an `allowList` whose pages offer files from another host
  (a file server, a CDN) need that host in the list. Profiles without an `allowList` behave as before.
- **Allow list entries can require HTTPS and a port** ([#35](https://github.com/ict-baden/industrialkioskbrowser/issues/35)):
  every entry was reduced to its host, so `https://wms.example.com` also allowed `http://wms.example.com:8080` and a
  network attacker could move a kiosk to plain HTTP on an allowed host. An entry with a scheme now allows only that
  scheme, an entry with a port only that port (`https://example.com`, `example.com:8443`, `https://example.com:8443`).
  The JavaScript API follows the same limits. **Behaviour change:** only for entries that are written with
  `http://`/`https://` or with a port – plain host entries (`example.com`, `*.example.com`) allow every scheme and
  port as before. The start URL always loads; its host stays allowed as a whole unless the list has its own entry
  for it. See [Configuration](docs/configuration.md#allowlist-entries).
- The "page not allowed" message (`IKB-0010`) names scheme and port when the host is allowed and only they are not.
- Allow list: IP addresses match exactly (an entry `1.20` no longer matches `192.168.1.20`); IPv6 entries work
  without brackets and with a port (`[fd00::1]:8080`); a list whose entries cannot be read no longer falls back
  to "every host" when the start URL cannot be read either; a backslash before `@` is read the way the WebView
  reads it.
- JavaScript API: a start URL on a non-standard port (`http://192.168.1.20:8080/app`) gets an origin rule with its
  port. According to the WebView documentation a rule without a port only covers ports 80 and 443, so the API
  was missing for such profiles (confirmed on a Zebra device with Android 15: the API is there on port 8767).
- **No configuration text in the error message, second case** ([#26](https://github.com/ict-baden/industrialkioskbrowser/issues/26)):
  0.8.0 cut the input out of JSON syntax errors. A configuration that is valid JSON but not an object – wrapped in
  `[…]`, quoted once too often by a staging tool, or not JSON at all (`adminPassword=…`) – still put its whole text,
  including a plain `adminPassword`, into Logcat and *Settings → Last provisioning error*. The message now reads
  `Invalid JSON: expected an object {…}, found JSONArray` (or `String`).
- **Huge configuration files are refused before they are read** ([#29](https://github.com/ict-baden/industrialkioskbrowser/issues/29)):
  0.8.0 refuses configuration texts over 16 MB, but a configuration file (app folder, `/enterprise/usr/`) was read
  into memory first. A file of several hundred megabytes ended in `OutOfMemoryError` and, because the file is
  looked at again on every start, in a crash loop. The file size is now checked before reading; the file is
  refused once with *Configuration is larger than 16 MB* (`IKB-0100`).
### Fixed

- **A certificate error of an embedded resource no longer replaces the page** ([#27](https://github.com/ict-baden/industrialkioskbrowser/issues/27)):
  one image, script or frame from a host with an invalid or expired certificate turned the whole page into the
  error page `IKB-0007` – a single third-party resource, or a network attacker forging one certificate, made a web
  app unusable. The resource is still refused, but the page stays. **Behaviour change:** the error page now
  appears only when the certificate error concerns the page itself or a resource on the same host.
- **No sign-in dialog for hosts outside the allow list** ([#31](https://github.com/ict-baden/industrialkioskbrowser/issues/31)):
  the dialog for HTTP authentication appeared for every resource, also for an image or a frame from a host the
  profile could never open – a way to ask the person at the device for the credentials of another system. With an
  `allowList` the dialog now only appears for allowed hosts and the host of the start URL; other requests are
  cancelled. **Behaviour change:** a resource on another host that needs HTTP authentication (for example an SSO
  or file server) needs that host in the `allowList`. Profiles without an `allowList` behave as before.
- **Text-selection menu without Share and Web search** ([#30](https://github.com/ict-baden/industrialkioskbrowser/issues/30)):
  a long press on text offered *Share*, *Web search* and the text actions of other apps. Each opens another app –
  without lock task mode a way out of the kiosk, and *Web search* a way around the allow list. **Behaviour
  change:** the menu now only offers cut, copy, paste and select all, in every profile.
- **Password dialogs lock after five wrong entries** ([#33](https://github.com/ict-baden/industrialkioskbrowser/issues/33)):
  the admin and exit password dialogs accepted any number of attempts, so a four-digit PIN could be tried out in a
  few hours. After five wrong entries in a row both dialogs now stay closed for 15 minutes – the same lock
  `INSTALL_CONFIG` and configuration files already have, with a counter of its own, kept across restarts. New
  error code `IKB-0106`. **Behaviour change:** someone at the device can lock the dialogs for 15 minutes at a time.
- **The error page for a lost connection reloads by itself** ([#41](https://github.com/ict-baden/industrialkioskbrowser/issues/41)):
  when the device gets its network back (and when the app returns to the front), the page that failed is loaded
  again. Until now the error page stayed until someone tapped *Try again* – a problem on devices that are only
  used with the scanner. Certificate and HTTP errors do not reload. Only the network of the device is watched: a
  server that is down while the Wi-Fi is fine still needs *Try again*.
- **A new `global.language` reaches an open profile right away** ([#39](https://github.com/ict-baden/industrialkioskbrowser/issues/39)):
  after `INSTALL_CONFIG`, a configuration file or the MDM changed the language, menu, toolbar and error pages of
  an open profile kept the old language until the user went back to the profile list.
- The CI script for the rolling `latest` release no longer fails when the old `latest` tag has no common ancestor
  with `main` (fresh history after a force push): the tag is moved ([#18](https://github.com/ict-baden/industrialkioskbrowser/issues/18)).

### Docs

- [Limitations](docs/limitations.md): Android's one-time hint "Viewing full screen" on Android 12 and later and
  how to switch it off during staging ([#40](https://github.com/ict-baden/industrialkioskbrowser/issues/40));
  scans are also typed into password fields, with the way for a page to refuse them
  ([#38](https://github.com/ict-baden/industrialkioskbrowser/issues/38), also in
  [Web integration](docs/web-integration.md#what-happens-on-a-scan)).
- The changelog no longer names a single test device ([#16](https://github.com/ict-baden/industrialkioskbrowser/issues/16)).

## [0.9.0] – 2026-11-25

### Added

- **Scan queue** (`scanner.queue`): scans that arrive while the page cannot take them wait and are
  delivered afterwards, one by one, in order, each with its own terminator key. The page counts as
  not ready while a page is requested or loading (until its `DOMContentLoaded` handlers ran, plus
  `settleMs`), after a terminator key until the navigation it starts has loaded or
  `navigationGraceMs` passed without one, while the page reports itself busy, and while a scan is
  being delivered. A scan that finds no focused text field waits for one instead of being dropped.
  Covers every scan source and pages with `ScannerNavigate` or their own scan handler. On by default
  with `maxPending` 20, `timeoutMs` 15000, `navigationGraceMs` 400, `settleMs` 200,
  `waitForFieldClear` true; older configurations get these defaults. `timeoutMs` counts from the
  last progress of the queue, not from when a scan was read: a long queue that moves on is not cut
  short, a first scan that cannot be delivered for that long is discarded. `waitForFieldClear`:
  after a scan with terminator key the next one waits while the focused field still holds that
  scan (pages that save with JavaScript and empty the field afterwards). *Settings → profile → Scanner* has the switch and the timeout.
  Scans that cannot be delivered are never dropped silently: error tone and a message with the
  value, new error codes `IKB-0040` (queue full), `IKB-0041` (no progress in time), `IKB-0042` (page
  left: error page or blocked navigation), `IKB-0043` (session closed). The scan button shows how
  many scans wait. Test server and guide: `tools/scan-queue/`, docs/testing-scan-queue.md.
- JavaScript API: `scanner.busy(timeoutMs)` and `scanner.ready()` hold scans back while the page
  saves or loads data; `scanner.status()` also reports `pending` and `ready`.

- All `scanner.queue` values can also be set on the device: *Settings → tap a profile*, section Scanner.

### Changed

- The scan tone (`sounds.scanOk`) plays as soon as a scan is read, also for pages with
  `ScannerNavigate`, instead of after the scan was typed.
- With the queue a scan is typed only after the previous scan's terminator keys and the wait after
  them, so values no longer run together in the field at high scan rates
  ([#19](https://github.com/ict-baden/industrialkioskbrowser/issues/19), not yet measured on a
  device). On pages that stay put after Enter this limits delivery to about two scans per second;
  faster bursts wait in the queue (`navigationGraceMs`).
- Pages that handle the scan event without a focused field and without `preventDefault()` now see
  the scan wait for a field and, after `timeoutMs`, `IKB-0041`. Call `preventDefault()` in such
  handlers, or switch the queue off.

## [0.8.0] – 2026-11-24

### Changed

- **Build: `versionCode` with an offset.** The CI run number started again at 1; the `versionCode` is now the run number plus 100 and so stays above every earlier build (latest 75, Google Play has 50). The app itself behaves the same.
- **Release builds are shrunk and obfuscated with R8.** Google Play measures this under *Android vitals →
  Code optimisation* and warns below 25 %. Error codes, the JavaScript API, broadcast actions and the
  configuration format are unchanged. Every release now also contains `IndustrialKioskBrowser-<version>-mapping.txt`
  to translate stack traces back to source names; the App Bundle carries the same mapping, so the Play
  Console deobfuscates crash reports itself.

- The release APK contains ARM code (`arm64-v8a`, `armeabi-v7a`) and `x86_64` for Chromebooks, but no 32-bit x86: with ML Kit for OCR every processor type adds about 11 MB. Google Play delivers only the device's code from the app bundle. Camera and autofocus are declared optional, so Play keeps offering the app on devices without them. Debug builds keep all four for the emulator.

### Added

- Own CA certificates: `global.trustedCertificates` takes company CAs (PEM or resource) and SHA-256 fingerprints of self-signed server certificates, for devices where the CA cannot be installed into the Android certificate store. Import a `.crt`/`.pem` file under *Settings → Security → Trusted certificates*. Only an unknown CA is overridden; expired certificates and wrong host names are still refused. New error code `IKB-0105`.

- **Text recognition (OCR)** with the camera ([#49](https://github.com/ict-baden/industrialkioskbrowser/issues/49)):
  switch *Barcode | Text* on the camera screen, menu entry *Recognise text*, JS bridge
  `scanner.trigger({mode: "text"})`. `scanner.ocr`: tap a recognised line (`pick`) or take the first line that
  matches a regular expression by itself (`pattern`, confirmed over several frames), clean-up to digits/letters,
  length limits, start in text mode. Result through `scanner.data` with the type `ocr`, `source: "ocr"` for the
  page. Recognition with **Google ML Kit** 16.0.1 (bundled Latin model, offline) – the first component that is
  not open source; ML Kit may send anonymous usage statistics to Google (docs/data-and-privacy.md). The APK grows
  from about 14 to about 57 MB (ML Kit's native OCR library for four processor types; an app bundle from Google
  Play only carries the one of the device, about +11 MB). New error code `IKB-0032`.
- **NFC tags** ([#50](https://github.com/ict-baden/industrialkioskbrowser/issues/50)): reader mode while the
  browser is in front. `scanner.nfc`: tag ID (hex or decimal, reversed byte order, separator), stored NDEF text
  or link, or "NDEF, otherwise ID". Delivered like a scan through `scanner.data` with the type `nfc`,
  `source: "nfc"` for the page. Profile settings show whether NFC is on. New permission `NFC`, error codes
  `IKB-0033`, `IKB-0034`.
- `scanner.status()` of the JS bridge also reports `ocr`, `nfc` and `nfcOn`.

- **Scanning with the camera** on devices without a scan engine ([#48](https://github.com/ict-baden/industrialkioskbrowser/issues/48)):
  the app detects whether the device has one (Zebra: DataWedge's scanner list, Honeywell: scanner service) and
  otherwise opens a full-screen camera view with aiming frame and torch from the scan button and from
  `scanner.trigger()`. New setting `scanner.engine` (`auto`, `hardware`, `camera`), also in the profile dialog
  ("Scan with"). Decoding with [zxing-cpp](https://github.com/zxing-cpp/zxing-cpp) 3.1.1, camera with CameraX 1.5.3
  (see THIRD-PARTY-NOTICES.txt). New error codes `IKB-0030` (no camera permission) and `IKB-0031` (camera not
  available).
- **Camera scanner settings** `scanner.camera` (same fields as Industrial Keyboard): barcode types, aiming
  (`frame`, `center` with crosshair as pick list, `anywhere`), continuous scanning with duplicate delay and a
  counter, confirmation over 1–3 frames, length limits, zoom (with a 1×/2×/3× button), flashlight at start,
  light-on-dark codes, beep, vibration, timeout.
- **Scan data formatting** `scanner.data` for every scan (camera, DataWedge, Honeywell, broadcast): prefix,
  suffix, trim, remove spaces, upper/lower case, strip characters at start/end, replacements (also regular
  expressions), GS1 as `(01)…` or raw, group separator replacement, and rules per barcode type, length, start
  or pattern that change or drop a code. See [Configuration](docs/configuration.md#scannerdata).
- **All profile settings on the device:** *Settings → tap a profile* opens a screen with every field of the
  profile – general, kiosk, display, keyboard, sounds, error pages, scanner, camera and scan data. Lists that do
  not fit a phone (injections, key remapping, hotkeys, replacements, rules) show their count. New profiles are
  still created with the short dialog.
- **Export as barcode:** *Settings → Export as barcode* shows the configuration as a QR code for the next
  device; long configurations are compressed (`ICTZ1:` + base64url of DEFLATE). All imports (barcode, file,
  broadcast, managed configuration) accept this form. Too large for a QR code: `IKB-0104`. QR codes are made with
  the QR Code generator library by Project Nayuki (MIT).

### Fixed

- **Text recognition in R8 release builds:** R8 removed the no-arg constructors ML Kit uses to create its components by reflection, so OCR did not start in a release build (`NoSuchMethodException …Registrar.<init>`, seen on a Zebra device). Keep rule in `app/proguard-rules.pro`.

### Docs

- README links the product page on ict-baden.de (link row at the top, German note, footer).
- Google Play listing linked from the README, [Deployment](docs/deployment.md) (Intune: use the
  listing of ICT-Baden, never a private upload of the APK) and [Google Play](docs/play-store.md).

## [0.7.0] – 2026-11-06

### Changed

- **New name: Industrial Kiosk Browser** (formerly *Pforte*, before that *EnterpriseBrowser*), matching
  [Industrial Keyboard](https://github.com/ict-baden/industrialkeyboard). Package name
  `de.ictbaden.industrialkioskbrowser`, so Android and the EMM see a new app – see [Deployment](docs/deployment.md).
  Also renamed: broadcast actions (`de.ictbaden.industrialkioskbrowser.action.BARCODE`, `…action.INSTALL_CONFIG`),
  JavaScript API `window.IndustrialKioskBrowser` and event `industrialkioskbrowser:scan`, DataWedge profile
  "Industrial Kiosk Browser", configuration file `industrialkioskbrowser.json`, error codes `IKB-…` (same numbers as
  `PFT-…`), retry link `industrialkioskbrowser://retry` (`pforte://retry` and `ebrowser://retry` still work).
  Release files are called `IndustrialKioskBrowser-<version>`.

### Docs

- [Limitations](docs/limitations.md): the signing key of the new package name is set up; releases contain the
  signed APK and the App Bundle for Google Play.

## [0.6.1] – 2026-10-21

### Fixed

- **A new configuration reaches an open profile right away**, as 0.6.0 promised: an `INSTALL_CONFIG` broadcast
  restarts the session immediately, a configuration file (app folder or `/enterprise/usr/`) within about five
  seconds. Before, both only took effect when the app came back to the front (the MDM already worked).
- Store texts no longer say the device *stays* locked to the allowed apps: it *can* be limited to them, and
  without an allow list every host is allowed.

### Changed

- Release notes are taken from this changelog. A release built before the signing key is set up is marked
  *Latest* and says at the top that the signed APK will follow.
- The download badge and the install steps in the README point to the latest release.

## [0.6.0] – 2026-10-21

### Changed

- **New name: Pforte** (formerly *EnterpriseBrowser*; the old name is a product of another vendor).
  Package name `de.ictbaden.pforte`, so **Android and the EMM see a new app**: distribute Pforte, roll out the
  configuration again (same JSON format, file name now `pforte.json`) and remove the old app – see
  [Deployment](docs/deployment.md). Also renamed: broadcast actions (`de.ictbaden.pforte.action.BARCODE`,
  `…action.INSTALL_CONFIG`), JavaScript API `window.Pforte` and event `pforte:scan`, DataWedge profile "Pforte",
  error codes `PFT-…` (same numbers as `EB-…`), retry link `pforte://retry` (`ebrowser://retry` still works).
- A tap on the launcher icon no longer closes the open web session.
- Settings, configuration files and the MDM take effect in an open profile right away: the session starts again
  with the new configuration instead of after an app restart.
- The back key skips error pages and the address that failed; with nothing to go back to it opens the menu, so a
  kiosk without toolbar is never stuck on an error page.
- `ScannerNavigate` templates with leading spaces before `javascript:` work.
- Store texts and [Data and privacy](docs/data-and-privacy.md) are precise: an empty `allowList` allows every
  host, the admin password is optional, Google Safe Browsing of the Android WebView stays on.
- Info links point to https://ict-baden.de (privacy policy, website, legal notice).
- Spanish, French and Chinese are marked as machine translations in the language picker.

### Added

- `scanner.genericIntent` (`auto`/`on`/`off`): the generic scan broadcast `<package>.action.BARCODE`, which any
  app can send, is by default only accepted on devices without a Zebra or Honeywell scanner.
- Releases contain an SBOM (CycloneDX, `Pforte-<version>.cdx.json`); build provenance attestation is prepared
  for the public repository. The CI checks `THIRD-PARTY-NOTICES.txt` against the libraries in the APK.
- [Limitations](docs/limitations.md) and [Security review](docs/security-review.md).

### Security

- **A configuration file in the app folder** (`Android/data/<package>/files/`) needs the admin password once one
  is set (`global.adminPassword` in plain text) and never replaces it; without a password it is only accepted on
  managed devices and from Android 11 on. After the import the file is deleted, so the plain password does not
  stay readable. Files in `/enterprise/usr/` are trusted as before.
- After 5 wrong admin passwords, broadcasts (and, counted separately, app-folder files) are refused for 15 minutes.
- Password hashes with more than 600,000 PBKDF2 iterations are rejected.

### Fixed

- French store texts contained broken characters instead of dashes.
- `THIRD-PARTY-NOTICES.txt` listed outdated versions and missed AndroidX WebKit.

### Also new since 0.5.0 (developed under the former name)

- **Security: configuration broadcasts (`INSTALL_CONFIG`) are only accepted with the admin password, or – while
  no password is set – on devices managed by an EMM.** Before, any app on an unmanaged device could replace the
  configuration (e.g. the start URL). **Action needed** if you configure unmanaged devices by broadcast (StageNow
  without EMM, adb): set an admin password first and send it as `admin_password`, or use the configuration file
  (`/enterprise/usr/pforte.json`). Refused broadcasts are shown under Settings → Configuration.
- An empty password (settings dialog or a broadcast without `admin_password`) no longer crashes the app on Android.

- **User interface in five languages:** English, German, Spanish, French and Chinese (simplified). It follows the
  device language; `global.language` or **Settings → Design → Language** set it per device.
- Error messages and error pages show a code such as `PFT-0001` ([list](docs/error-codes.md)), so support can identify
  them in any language. Custom error page templates get the placeholders `{{code}}`, `{{retry}}` and `{{lang}}`.
- **Settings → Info** now shows data and privacy, licence, third-party licences, source code, support, website and
  legal notice; new page [Data and privacy](docs/data-and-privacy.md).
- Long single words in the menu are hyphenated instead of being cut in the middle.
- Prepared for Google Play: the CI also builds a signed App Bundle (`.aab`), store texts in five languages and store
  graphics in `fastlane/`, Play Console answers in [docs/play-store.md](docs/play-store.md).

## 0.5.0

Released under the former name *EnterpriseBrowser*.

- **New package name `de.ictbaden.enterprisebrowser`** (previously a personal `io.github.…` package name), following the ICT-Baden guidelines. Android and the MDM see a **new app**: uninstall the old one, distribute the new one and roll out the configuration again.
- The broadcast actions change accordingly: `de.ictbaden.enterprisebrowser.action.BARCODE` and `…action.INSTALL_CONFIG`. Update scanner apps or StageNow/MDM profiles that send them.
- Debug builds are called `de.ictbaden.enterprisebrowser.debug` and can be installed next to the release.
- Release APKs are signed by the CI with the ICT-Baden key and published under fixed links (release `latest`) with checksums.
- Licence: MIT, © ICT-Baden.

Fixed – all found and verified on a Zebra device (Android 15, DataWedge):

- **Every error page crashed the app** (no Wi-Fi, server down, certificate error, blocked
  page): the placeholder pattern of the error page is invalid for Android's regex engine.
- **The error tone could crash the app** when the audio track could not be created.
- **Form posts bypassed the allow list:** a `<form method="post">` could send data to and open a
  host outside `allowList`. Such requests are now stopped before they leave the device.
- `viewport.mode: fixed` and `viewport.metaOverride` had no effect on pages with their own
  viewport tag.
- `ScannerNavigate` with a relative target (`/item?code=%s`) did nothing; it is now resolved
  against the current page.

## 0.3.1

- App, documentation, examples and screenshots are now in **English**.
- Example configurations use neutral placeholder systems only.

## 0.3.0

- **New design** (Material 3): start screen with gradient header and profile cards,
  toolbar with address line and scan button, bottom sheet menu, redesigned settings and
  dialogs, splash screen.
- **Custom design:** `global.branding` (title, subtitle, brand color, logo) and
  `profiles[].color`; in the app under Settings → Design including a color palette and
  logo import. Text and icon colors adapt to light brand colors.
- Clear error pages (server not found, timeout …) in the brand color; fixed the error
  page in dark mode.
- The built-in demo is called "Built-in demo" in the UI.
- Example configurations in `examples/`, automatically tested against the parser.
- Documentation with screenshots (rendered from the UI code), deployment guide and web
  integration guide.

## 0.2.0

- `viewport`, `keyboard` (remapping, hotkeys, macros), `injections`, `resources`,
  `errorPages`, `sounds`.
- PNG launcher icons, so MDM consoles such as SOTI show the icon.

## 0.1.0

- First version: profiles, allow list, Zebra DataWedge / Honeywell / intent scanners,
  meta tags, JavaScript API, kiosk options, managed configuration, configuration file,
  INSTALL_CONFIG broadcast, QR import.
