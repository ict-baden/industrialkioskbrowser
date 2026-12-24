[← README](../README.md)

# Data and privacy

- [Summary](#summary)
- [What is stored on the device](#what-is-stored-on-the-device)
- [Connections](#connections)
- [Text recognition (ML Kit)](#text-recognition-ml-kit)
- [Broadcasts](#broadcasts)
- [Deleting everything](#deleting-everything)

## Summary

Industrial Kiosk Browser **sends no data to ICT Baden**. There is no telemetry, no crash reporting,
no update check and no account. The browser connects to the web apps you configure (the start
URLs) and to the pages they lead to. With an `allowList` only those hosts can be opened;
**with an empty `allowList` every host is allowed** – set one for kiosk devices.

The Android System WebView, which renders the pages, checks addresses against Google Safe
Browsing (see [Connections](#connections)). Since 1.1.0 the app has switched off what the Google
components in it could report about their use: the statistics of the text recognition library
([ML Kit](#text-recognition-ml-kit)) and the diagnostic data of the WebView.

The operator of the devices (your company) is responsible for the data in those web apps;
ICT Baden processes none of it.

## What is stored on the device

In the app's private storage, which other apps cannot read:

| What | Content |
|---|---|
| `files/config.json` | The [configuration](configuration.md), including resources (logos, CSS, JS). Passwords only as salted PBKDF2 hashes. `config.json.bak` next to it is a second copy; `config.json.broken` is a damaged file that could not be read. |
| `shared_prefs/provisioning.xml` | Which configuration sources were applied already, the last provisioning error and the notes on the last configuration (field names, no values). |
| `shared_prefs/admin_gate.xml` | How many wrong passwords were entered in a row and until when the check is locked – separately for the dialogs, broadcasts and files. No passwords. |
| Cookies, cache, web storage, service workers | Like any browser, for the configured web apps. Cleared when a profile with `clearCookiesOnStart` / `clearCacheOnStart` opens and, with `idle.clearData`, after a time without use and after a start of the app; service workers and their caches only with both and Android System WebView 133 or newer ([Profiles](configuration.md#profiles)). |
| `cache/` | Copies of the sounds in the configuration (`res:…`), so that Android can play them. |

**Downloads** from web apps (only if `allowDownloads` is on) are in the app's folder of the shared storage,
`Android/data/<package>/files/Download/`. **Up to Android 10 every app with the storage permission can read them
there**, from Android 11 on other apps cannot; someone with the unlocked device on USB can on every version. They
stay until someone deletes them or the app is uninstalled. The [configuration file](deployment.md#configuration-file) in the
folder above it is no safer, which is why the app deletes one with a plain password after reading it.

Configuration and browser data are excluded from Android backup and device transfer.

## Connections

| Connection | When |
|---|---|
| The web apps of your profiles | When a profile is opened, and to the hosts its pages navigate to. With an `allowList` only those hosts; with an empty `allowList` any host. |
| The server of a page that could not be loaded | While the connection error page is on screen (since 1.1.0): a DNS lookup and a TCP connection to the host and port of that page to see whether the server is back, closed at once and without any data in it. At most one a minute after the first minute; `errorPages.autoRetry: false` switches it off. |
| Google Safe Browsing (by the Android System WebView) | While pages load, the WebView compares shortened hashes of the addresses with a list from Google to warn about malware and phishing. This is a feature of Android that Industrial Kiosk Browser deliberately leaves on; the app adds nothing to it. |
| Links in *Settings → Info* (source code, support, website, legal notice) | Only when you tap them; they open in the device's browser. |
| Google (usage statistics of ML Kit) | **Not since 1.1.0.** Up to 1.0.1 when text recognition was used – see [Text recognition](#text-recognition-ml-kit). |
| Google (diagnostic data of the Android System WebView) | **Not since 1.1.0**: the app opts out of it (`android.webkit.WebView.MetricsOptOut`). Up to 1.0.1 only if the user of the device had agreed to send diagnostic data to Google. |

A web page can use the camera only on a host of the `allowList` or, without a list, on the host of the start
URL and its subdomains. Android asks once for the app, not for each page. The pictures then go to that web
app, not through ICT Baden.

Nothing else from the app itself. Debug builds additionally allow remote debugging with Chrome DevTools over USB
and write the console messages of the pages to the system log (Logcat); release builds do neither (since 1.1.0).

## Text recognition (ML Kit)

Text recognition (`scanner.ocr`) uses Google ML Kit with the model built into the app: the camera
picture is analysed on the device, the picture and the recognised text are **not** sent anywhere.
ML Kit is not open source; it is used under the
[ML Kit Terms of Service](https://developers.google.com/ml-kit/terms).

ML Kit collects usage statistics for Google: according to
[Google](https://developers.google.com/ml-kit/android-data-disclosure) device model, Android and app version, which
function was used, how long it took, error codes and an identifier of the installation – no pictures and no text.

- **Since 1.1.0 they do not leave the device.** ML Kit hands them to Google's `datatransport` library, and the
  app removes the part of that library that uploads (`CctBackendFactory`) from its manifest. The library
  then finds no way to send them and discards them; what an older version had left on the device is deleted as well.
  The CI checks every release APK for this before it is published.
- **Up to 1.0.1 they were sent** (to `firebaselogging.googleapis.com`) as soon as someone opened the text
  recognition; this page said that the app cannot switch it off. If such a version has to stay on a device, set
  `scanner.ocr.enabled: false` in every profile, then ML Kit is never started, or block the device's access to
  Google with your firewall/MDM.

NFC tags (`scanner.nfc`) are read on the device; nothing is sent.

## Broadcasts

On the device, the browser exchanges broadcasts with scanner services and the MDM – see
[Configuration → scanner](configuration.md#scanner) and [Deployment](deployment.md):

| Direction | What |
|---|---|
| sends | DataWedge or Honeywell API calls (profile, soft trigger) |
| receives | Scans from DataWedge, Honeywell or `<package>.action.BARCODE` |
| receives | `<package>.action.INSTALL_CONFIG` – only with the admin password, or on an EMM-managed device while no password is set |

## Deleting everything

- A profile with `clearCookiesOnStart` and `clearCacheOnStart` starts without old browser data: cookies,
  cache, local storage and IndexedDB. Service workers and what they keep in their caches (Cache Storage,
  used by web apps that also work offline) are deleted with it from Android System WebView 133 on; an older
  WebView offers no way to delete them, so they stay on the device (before 1.1.0 they always did).
- [`idle`](configuration.md#idle) with `clearData` does the same when nobody has used the browser for the time you set,
  and when the profile opens for the first time after a start of the app (since 1.1.0). Downloaded files stay.
- Android *Settings → Apps → Industrial Kiosk Browser → Storage → Clear storage*, or uninstalling the app, removes all of it.
