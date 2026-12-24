# Configuration

The whole configuration is **one JSON file**. It is distributed through your MDM
([Deployment](deployment.md)), imported/exported in the app under **Settings**, or read
from a QR code. Ready-made templates are in [`examples/`](../examples) – each of them is
checked against the app by the automated tests.

> 💡 Only `startUrl` is required. Everything else has sensible defaults – the minimal
> configuration is [three lines long](../examples/minimal.json).

## Contents

- [Overview](#overview)
- [`global`](#global) – passwords, kiosk, branding
- [Profiles](#profiles) – start URL, allow list, basics
- [`viewport`](#viewport) · [`keyboard`](#keyboard) · [`injections`](#injections) ·
  [`errorPages` and `sounds`](#errorpages-and-sounds) · [`kiosk`](#kiosk) · [`idle`](#idle) (shared devices) ·
  [`scanner`](#scanner) ·
  [`scanner.camera`](#scannercamera) · [`scanner.ocr`](#scannerocr) (text recognition) ·
  [`scanner.nfc`](#scannernfc) · [`scanner.queue`](#scannerqueue) (scans while the page is busy) ·
  [`scanner.data`](#scannerdata) (scan data formatting)
- [Resources](#resources)
- [Custom design](#custom-design)

## Overview

```json
{
  "version": 2,
  "global": {
    "adminPassword": "secret",
    "exitPassword": "also-secret",
    "hideExit": false,
    "branding": { "title": "North Logistics Center", "color": "#00796B", "logo": "res:logo.png" }
  },
  "resources": {
    "logo.png": { "base64": "iVBORw0KGgo..." },
    "fix.css":  { "text": "input { min-height: 44px; }" }
  },
  "profiles": [
    {
      "id": "warehouse",
      "name": "Warehouse",
      "startUrl": "https://wms.example.com/",
      "color": "#1565C0",
      "allowList": ["example.com", "sso.example.org"],
      "launchOnStartup": true,
      "userAgent": "{default} WMS-Terminal",
      "clearCacheOnStart": false,
      "clearCookiesOnStart": false,
      "allowFileUpload": false,
      "allowDownloads": true,
      "viewport":   { "mode": "device", "fitToScreen": false, "textZoom": 100, "pinchZoom": true },
      "keyboard":   { "soft": "system", "showOnFocus": false, "hotkeys": { "toggleKeyboard": "F12" } },
      "injections": [ { "match": { "url": "/pick/" }, "css": "res:fix.css" } ],
      "errorPages": { "showHttpErrors": false, "autoRetry": true },
      "sounds":     { "scanOk": "none", "error": "error" },
      "kiosk":      { "hideToolbar": false, "immersive": false, "keepScreenOn": true, "orientation": "auto" },
      "idle":       { "minutes": 0, "warnSeconds": 15, "clearData": false },
      "scanner":    { "enabled": true, "terminator": "enter", "injectIntoFocusedField": true, "genericIntent": "auto", "engine": "auto",
                      "camera": { "aim": "frame", "continuous": false }, "data": { "prefix": "", "suffix": null },
                      "queue": { "enabled": true, "timeoutMs": 15000, "waitForFieldClear": true } }
    }
  ]
}
```

Invalid values are refused with a message that names the field (import dialog
or **Settings → Last provisioning error**). Every source replaces the whole profile list;
passwords that are not set keep their current value.

**Notes (since 1.1.0).** What the app does not understand is still ignored, but no longer silently:
unknown fields (`profiles[0].allowlist: unknown field, it is ignored – did you mean allowList?`),
unknown values the default stands in for (`"terminator": "tab-enter"`), switches that are neither
`true` nor `false`, allow list entries that cannot be read, unknown key names and sounds. The import
dialog lists them before you confirm, later they are under **Settings → Configuration → Notes on the
last configuration**, and `INSTALL_CONFIG` appends them to its result text. They name the place, never
the value. Keys that start with `_` (comments) and `$schema` are skipped.

## `global`

| Field | Meaning |
|---|---|
| `adminPassword` / `adminPasswordHash` | Protects the settings. Plain text is hashed on import (PBKDF2); exports only contain the hash. |
| `exitPassword` / `exitPasswordHash` | Asked for when exiting. |
| `hideExit` | Hides "Exit" and "Profiles" (kiosk). |
| `language` | `auto` (default: the device language), `en`, `de`, `es`, `fr` or `zh-Hans`. Can also be changed in the app under **Settings → Design → Language**. |
| `branding.title` | Title of the start screen (default: "Industrial Kiosk Browser") |
| `branding.subtitle` | Subtitle (default: device manufacturer and model) |
| `branding.color` | Brand color `#RRGGBB` for the start screen, toolbars and error pages |
| `branding.logo` | Logo as a resource, e.g. `res:logo.png` (PNG/JPEG/WebP) |
| `trustedCertificates` | Own certificates trusted in addition to the Android certificate store, see [Own CA certificates](#own-ca-certificates). Also in the app under **Settings → Security → Trusted certificates** (import a `.crt`/`.pem` file). |

### Own CA certificates

The browser trusts the Android system CAs and the CAs in the user certificate store – that is where an
EMM installs a company CA, and that remains the preferred way. Where this is not possible (no EMM;
Android 11 and later no longer let apps or users install a CA easily), put the certificates into
`global.trustedCertificates`. Each entry is one of:

- PEM text of a CA certificate (`-----BEGIN CERTIFICATE-----…`, `\n` for line breaks in JSON),
- `res:<name>` – a [resource](#resources) with a PEM or DER certificate,
- `sha256:<fingerprint>` – the SHA-256 fingerprint of one server certificate (64 hex digits, colons
  allowed), for a self-signed device such as a printer or PLC web page.

A certificate signed by one of the listed CAs is accepted for the hosts it was issued for: the host of
the address must be in its `subjectAltName` – as a DNS name (`wms.example.com`, or `*.example.com` for
one level below) or, for `https://10.0.0.5`, as an IP address. The common name (CN) alone does not
count, as in every current browser. Expired or not yet valid certificates and certificates for another
host are refused (`IKB-0007`). The WebView reports only the server certificate, not the chain: list the
CA that issued it – the intermediate CA when there is one, not only the root. The CA has to be marked as
a CA (`basicConstraints: CA:TRUE`; old X.509 version 1 roots, which have no such field, are accepted).

A fingerprint (`sha256:`) stands for exactly this one certificate. It is accepted whatever host name and
dates it contains, and stops working when the device gets a new certificate. The certificate of a device
itself (PEM, not a CA) as an entry is accepted for this device under every name until it expires, but not
for anything signed with it.

> **Changed in 1.1.0:** up to 1.0.1 a certificate of a listed CA was accepted for **every** host name. A
> server whose certificate does not contain the host name or IP address the start URL uses is now refused.
> Issue a certificate with the right `subjectAltName`, use the name that is in it, or pin the server's
> certificate with `sha256:`.

```json
"global": {
  "trustedCertificates": [
    "res:company-issuing-ca.pem",
    "sha256:d1:56:ea:65:66:00:cb:11:f0:f3:36:3b:ad:9f:03:2e:80:19:74:12:91:c4:2a:b0:65:2a:5d:01:ae:56:e6:88"
  ]
},
"resources": { "company-issuing-ca.pem": { "text": "-----BEGIN CERTIFICATE-----\nMIID…\n-----END CERTIFICATE-----\n" } }
```

## Profiles

| Field | Default | Meaning |
|---|---|---|
| `id` | from `name` | Unique ID |
| `name` | `startUrl` | Display name |
| `startUrl` | – | **Required**, `http://` or `https://` |
| `color` | brand color | Color of the profile card and toolbar, `#RRGGBB` |
| `allowList` | `[]` | Allowed hosts including subdomains (`example.com` also allows `a.example.com`). **Empty = every host allowed** – set an allow list on kiosk devices. The host of the start URL is always allowed. Applies to main-frame navigations and to downloads. One text with commas (`"example.com, sso.example.org"`) is read as well since 1.1.0 (before, it was ignored and every host was allowed; a device that has applied such a configuration needs it again); a value of another type is refused. Without a list, only pages of the start URL's host (and its subdomains) may use the camera. |
| `launchOnStartup` | `false` | Open this profile directly when the app starts. Since 1.1.0 also when the first configuration arrives while the start screen is already open (MDM, file, `INSTALL_CONFIG`), and when the app is started again after *Exit*. It opens once; whoever goes back to the profile list stays there. |
| `userAgent` | default | Custom user agent; `{default}` is replaced by the default user agent |
| `clearCacheOnStart`, `clearCookiesOnStart` | `false` | Clear when the profile opens (e.g. a fresh SAP session): `clearCacheOnStart` the cache and the web storage, `clearCookiesOnStart` the cookies. All profiles share this data. **Service workers and their caches (Cache Storage) only go when both are on** and the Android System WebView is version 133 or newer; the menu item *Clear cache* does not touch them either. With `clearCookiesOnStart` the start page loads once the cookies are gone (since 1.1.0). |
| `allowFileUpload` | `false` | Allow `<input type="file">`. When it is off, tapping such a field shows `IKB-0015` |
| `allowDownloads` | `true` | Downloads through the Android DownloadManager. With an `allowList` only files from allowed hosts are downloaded (`IKB-0014` otherwise). Switch it off on kiosk devices that do not need downloads. |

### `allowList` entries

An entry is a host name, optionally with a scheme and a port. Subdomains are always included, a path is ignored.

| Entry | Allows |
|---|---|
| `example.com`, `*.example.com` | `example.com` and its subdomains, `http` and `https`, every port |
| `https://example.com` | only `https`, every port – `http://example.com` is refused |
| `example.com:8443` | only port 8443, `http` and `https` |
| `https://example.com:8443` | only `https` on port 8443 |
| `https://example.com:443` | only `https` on the standard port (a URL without a port uses 443 for `https`, 80 for `http`) |
| `10.0.0.5`, `[fd00::1]:8080` | IP addresses match exactly; IPv6 addresses with a port need the brackets |

The start URL itself always loads. Its host is allowed as a whole – any scheme and port – unless the list has
an entry of its own for that host (or a parent domain): then that entry decides. So to keep a profile on HTTPS,
put the host of the start URL into the list with `https://`. Entries that cannot be read (a port that is not a
number, a scheme other than `http`/`https`) allow nothing. A refused address shows `IKB-0010`; when only the
scheme or the port is not allowed, the message names them (`http://example.com:8080`). The same limits apply to
the [JavaScript API](web-integration.md#javascript-api). Domains with umlauts can be written either way,
`müller.example` or `xn--mller-kva.example` (since 1.1.0; before, only the second form worked).

## `viewport`

| Field | Default | Meaning |
|---|---|---|
| `mode` | `page` | `page`: the page decides its width (like Chrome). `device`: always the device width. `fixed`: fixed layout width `width`, scaled to the screen. |
| `width` | `0` | Layout width in CSS pixels (only for `fixed`, required) |
| `initialScale` | `0` | Initial zoom in percent, `0` = automatic |
| `fitToScreen` | `true` | Fit pages that are too wide when loading |
| `textZoom` | `100` | Font size in percent (25–400) |
| `pinchZoom` | `true` | Pinch to zoom |
| `metaOverride` | – | Replaces the page's viewport meta tag, e.g. `width=device-width, initial-scale=1` |

> **Tip for classic scanner web apps:** `"viewport": { "mode": "device", "fitToScreen": false }`
> renders at device width without zooming out.
> Version 1 files with `textZoom`/`pinchZoom` directly on the profile are still read.

## `keyboard`

```json
"keyboard": {
  "soft": "system",
  "showOnFocus": false,
  "showOnPageLoad": false,
  "backKey": "{BACK}",
  "remap": [
    { "key": "BUTTON_L1", "send": "{TAB}" },
    { "key": "F5", "send": "{NAVIGATE-REFRESH}" },
    { "key": "VOLUME_UP", "send": "system" },
    { "key": "F7", "send": "" }
  ],
  "hotkeys": { "toggleKeyboard": "F12", "menu": "F11" },
  "longPressDigitsAsF": false
}
```

| Field | Meaning |
|---|---|
| `soft` | `system` (Android keyboard) or `none` (never shown) |
| `showOnFocus` | Default `true`. `false`: the keyboard does not appear when tapping a field, only via the keyboard button in the toolbar or the hotkey |
| `showOnPageLoad` | Show the keyboard after every page load |
| `backKey` | Macro for the back key; `{BACK}` = go back or open the menu. Five times back within three seconds always opens the menu, whatever is set here (since 1.1.0) |
| `remap` | Hardware key (`key`: Android name without `KEYCODE_`, e.g. `F1`, `BUTTON_L1`, `ENTER`, or a number) → macro. `system` passes the key through, empty swallows it. |
| `hotkeys` | Action → key. Actions: `toggleKeyboard`, `menu`, `home`, `reload`, `back`, `forward`, `scan` |
| `longPressDigitsAsF` | Long press on 1–9/0 sends F1–F10 |

**Macros** (case-insensitive): plain text is typed,
`{TAB}`, `{BACK-TAB}`, `{ENTER}`, `{ESC}`, `{BS}`, `{DELETE}`, `{INSERT}`, `{HOME}`,
`{END}`, `{PAGE-UP}`, `{PAGE-DOWN}`, `{UP}` `{DOWN}` `{LEFT}` `{RIGHT}`, `{SPACE}`,
`{F1}`–`{F12}`, `{CTRL-C}`, `{HEX:00E4}`, `{OPEN-BRACE}`/`{CLOSE-BRACE}`,
`{PAUSE}` / `{PAUSE:500}`, actions `{BACK}`, `{NAVIGATE-BACK}`,
`{NAVIGATE-FORWARD}`, `{NAVIGATE-STOP}`, `{NAVIGATE-HOME}`, `{NAVIGATE-REFRESH}`,
`{SPECIAL:SCAN}`, `{MENU}`, `{KEYBOARD}`. Unknown tokens are typed as text.

## `injections`

Add your own CSS, JavaScript or HTML to pages – for example larger input fields for a
third-party web app, or a scan hook.

```json
"injections": [
  { "match": { "url": "/sap/bc/gui/sap/its/", "type": "contains" }, "when": "documentStart", "css": "res:sap.css" },
  { "match": { "url": "^https://wms\\.example\\.com/pick", "type": "regex", "source": "id=\"pickForm\"" },
    "when": "pageLoaded", "js": "res:pick.js", "frames": "main" },
  { "html": "<div class='banner'>TEST SYSTEM</div>", "position": "bodyStart" }
]
```

| Field | Meaning |
|---|---|
| `match.url` / `match.type` | `contains` (default), `prefix`, `regex`; without `url` the injection applies to every page. The page runs a `regex` as **JavaScript**: a leading `(?i)` (ignore case) is translated, other Java-only constructs (`\Q…\E`, `\A`, `\Z`, `\z`, `(?>…)`, `a++`, other inline flags) are refused on import since 1.1.0 |
| `match.source` | Only inject if the page source contains this text |
| `when` | `documentStart` (before first render, no flicker – default) or `pageLoaded` |
| `frames` | `main` (default) or `all` (only with `documentStart`) |
| `css` / `js` / `html` | Inline content or `res:<name>`; `<script>` inside HTML is executed |
| `position` | For HTML: `bodyEnd` (default), `bodyStart`, `head` |

An injection that fails is reported in the browser console and does not stop the others.

## `errorPages` and `sounds`

```json
"errorPages": { "template": "res:error.html", "showHttpErrors": false, "autoRetry": true },
"sounds": { "scanOk": "none", "error": "tone:1400:200:1000:200" }
```

- `template` – your own HTML with the placeholders `{{title}}`, `{{message}}`, `{{url}}`,
  `{{color}}` (brand color), `{{code}}` (translated "Error code: IKB-…", see [error codes](error-codes.md)),
  `{{retry}}` (label of the retry button), `{{auto}}` (since 1.1.0: the hint that the page reloads by itself, empty
  when it does not) and `{{lang}}` (language tag for `<html lang>`). The link `industrialkioskbrowser://retry` reloads (`ebrowser://retry` from older templates still works). Without a template
  the built-in error page is used (see [image](images/screen-error.png)).
- `showHttpErrors` – also replaces the server's error pages (HTTP ≥ 400).
- `autoRetry` – since 1.1.0, on by default: after a connection error (`IKB-0001` to `IKB-0003`, `IKB-0005`) the
  page reloads by itself as soon as the server can be reached again
  ([how it works](limitations.md#navigation-and-kiosk)). These tries play no error tone. Also in *Settings → profile*.
- Sounds: `none`, `beep`, `error`, `tone:<Hz>:<ms>[:<Hz>:<ms>…]` or `res:<name>`
  (audio file; one the device cannot play stays silent). `error` plays on error pages and blocked pages.

## `kiosk`

| Field | Default | Meaning |
|---|---|---|
| `hideToolbar` | `false` | Hide the toolbar. The menu then opens with the back key when there is no page to go back to, with the `menu` hotkey, or with five times back within three seconds – also on pages that handle "back" themselves (since 1.1.0) |
| `immersive` | `false` | Hide status and navigation bars |
| `keepScreenOn` | `true` | Keep the display on |
| `orientation` | `auto` | `auto`, `portrait`, `landscape` |

For a full kiosk also set `global.hideExit` and allow the app for **lock task** in your
MDM (dedicated device) – it then starts locked automatically.
Template: [`kiosk-single-app.json`](../examples/kiosk-single-app.json).

## `idle`

For devices several people share (since 1.1.0): when nobody has used the browser for a while, the session ends and
a new one starts with the start page. With `clearData` nobody goes on working under the sign-in of the colleague
before after a change of shift – also when the device was restarted in between. Off by default. Also in
*Settings → profile → Inactivity*.

```json
"idle": { "minutes": 10, "warnSeconds": 15, "clearData": true }
```

| Field | Default | Meaning |
|---|---|---|
| `minutes` | `0` | Reset after this many minutes without use (0–1440); `0` = never |
| `warnSeconds` | `15` | Before that a notice counts down this many seconds (0–120, `0` = no notice; at most half of `minutes`). The button, "back", any key, a tap next to the notice or a scan keep the session |
| `clearData` | `false` | The new session starts without cookies, cache and web storage, i.e. signed out. So does the first one after a start of the app. All profiles share this data. An old Android System WebView keeps some of it: [Limitations](limitations.md#security-trade-offs-for-intranets) |

<p><img src="images/screen-profile-idle.png" width="260" alt="Profile settings with the sections Kiosk and Inactivity"></p>

The new session starts like one after a new configuration: the history ("back"), the session storage and open
dialogs are gone, `clearCacheOnStart` and `clearCookiesOnStart` apply as whenever the profile opens. **With `clearData`
off the user stays signed in** as long as the web app keeps its session in a cookie – then only the page is reset.

- **What counts as use:** touches, keys, the on-screen keyboard and scans from every source, also in the settings and
  in the camera scanner, and coming back from the file chooser in time or with a file. In a dialog or a selection list
  only closing it counts.
- **What does not:** what the page does by itself. **A long operation nobody touches – a report, an upload – is reset
  as well.** Let the page call [`scanner.busy()`](web-integration.md#scan-queue) while it works, or choose the minutes
  accordingly: when the time is up while the page is busy or scans are waiting, it starts again.
- **While the device sleeps the time goes on.** If it is over when the device wakes up, the new session starts right
  away, without the notice. The same applies when the profile is opened again from the profile list.
- **The reset happens while the browser is in front.** Settings or a camera scanner left open (it closes by itself after
  `scanner.camera.timeoutSeconds`, unless that is `0`) keep it waiting until someone comes back to the browser. Once the
  time is over nothing in there saves the session any more: the new one starts with the way back, and a code the camera
  reads until then is discarded with a message (`IKB-0043`).
- **After a start of the app** – restart of the device, empty battery, update, *Force stop* – nobody knows how long the
  last user has been gone. With `clearData` the first session therefore starts without the data as well, even if it was
  only a minute. When Android ends the app in the background to save memory and brings the session back, the time goes
  on as if nothing had happened. A new configuration signs nobody out.
- After a reset the time only runs again once somebody uses the browser, so a device that nobody touches loads the
  start page once and not every few minutes.

## `scanner`

| Field | Default | Meaning |
|---|---|---|
| `enabled` | `true` | Scanner active when a page loads |
| `terminator` | `enter` | Keys sent after inserting: `none`, `tab`, `enter`, `tab+enter`, `enter+tab` |
| `injectIntoFocusedField` | `true` | Type the scan into the focused input field |
| `genericIntent` | `auto` | Accept scans from the broadcast `<package>.action.BARCODE` (see *Others* below): `auto` = only on devices without a Zebra or Honeywell scanner, `on`, `off`. Any app on the device can send this broadcast and thus type fake scans – turn it `off` where no other scanner app is used. |
| `engine` | `auto` | What reads the barcodes: `auto` = the scan engine of the device, or the camera if it has none; `hardware` = always the scan engine (as before 0.8.0); `camera` = always the camera, also on devices with a scan engine. |

| Device | Integration |
|---|---|
| Zebra | DataWedge intent API. On start a DataWedge profile "Industrial Kiosk Browser" is created (intent output on, keystroke off). Decoder settings are left alone and can be tuned in DataWedge/StageNow. DataWedge is a separate app, so the scan receiver has to be open to other apps as well; Android cannot tell who sent a scan. |
| Honeywell | Intent API of the Data Collection Service (the scanner is claimed with data intent output). The barcode type for `scanner.data.rules` comes from its `codeId` and `aimId` (since 1.1.0; before, rules with `symbologies` never matched there). |
| Camera | Devices without a scan engine (`engine: "auto"`) or `engine: "camera"`: the scan button and `scanner.trigger()` open a full-screen camera view with an aiming frame and a torch button; the first barcode read closes it and is delivered like a hardware scan. Decoding with zxing-cpp on the device, nothing leaves the device. Android asks for the camera permission on the first scan (or the MDM grants it). On Zebra, "no scan engine" means DataWedge lists neither a built-in scanner (`INTERNAL_IMAGER`, `INTERNAL_LASER` …) nor a connected Bluetooth/USB scanner; until DataWedge answers (at most 2 s after app start) the scan engine is assumed. Honeywell devices always count as having one. |
| Others | Any scanner app that broadcasts `de.ictbaden.industrialkioskbrowser.action.BARCODE` with the barcode in an extra (`data`, `…data_string`, `…decode_string`, `barcode_string`). By default only on devices without a Zebra or Honeywell scanner – `scanner.genericIntent: "on"` accepts it everywhere. |

Pages can control the scanner with meta tags – see [Web integration](web-integration.md).

Every field of a profile except the lists (injections, key remapping, hotkeys, replacements and
rules of the scan data) and the template of the error page can also be changed on the device:
**Settings → tap a profile**.

## `scanner.camera`

Settings of the camera scanner (`engine: "camera"` or devices without a scan engine). They do not
change the scan engine of the device – its decoders, aiming and illumination are set in
DataWedge or the Honeywell settings. The same fields exist in Industrial Keyboard.

| Field | Default | Meaning |
|---|---|---|
| `symbologies` | `[]` | Barcode types the camera reads; empty = all. Names: `aztec`, `codabar`, `code39`, `code93`, `code128`, `databar`, `databarexpanded`, `databarlimited`, `datamatrix`, `ean8`, `ean13`, `itf`, `maxicode`, `pdf417`, `micropdf417`, `qr`, `microqr`, `rmqr`, `upca`, `upce` |
| `aim` | `frame` | `frame`: only codes whose centre lies inside the aiming frame. `center`: only the code under the red crosshair in the middle (pick list – for labels with many codes side by side). `anywhere`: the whole picture, the code nearest the middle wins |
| `continuous` | `false` | The camera stays open and enters every new code at once (stock taking); close with ✕. The screen shows how many codes were entered and the last one |
| `duplicateDelayMs` | `1500` | Continuous mode: the same code is entered again only after this time (0–10000) |
| `confirmReads` | `1` | The same code must be read in this many frames in a row (1–3) – against misreads of damaged 1D codes |
| `minLength`, `maxLength` | `0` | Accepted text length (0 = no limit). Other codes are ignored and the camera keeps looking |
| `zoom` | `1.0` | Zoom when the camera opens (1.0–4.0). A button on the camera screen switches 1× → 2× → 3× |
| `torch` | `false` | Flashlight on when the camera opens |
| `inverted` | `true` | Also read light codes on a dark background |
| `beep`, `vibrate` | `true` | Feedback for every code read |
| `timeoutSeconds` | `60` | The camera closes after this time without a code (0–600, 0 = never) |

A configuration barcode (*Settings → Import from barcode*) is always read with the defaults
above, in the whole picture and at a higher resolution.

## `scanner.ocr`

Text recognition (OCR) with the camera – serial numbers, batch numbers, best-before dates, meter
readings that have no barcode. Recognition with Google ML Kit (bundled Latin model) on the device;
nothing is sent to Google ([Data and privacy](data-and-privacy.md#text-recognition-ml-kit), with
what applied up to 1.0.1). The camera screen gets a switch **Barcode | Text**. Text recognition is also in the menu
(*Recognise text*) and in the JS bridge (`scanner.trigger({mode: "text"})`) – on devices with a
scan engine too, as long as there is a camera. The recognised text goes through
[`scanner.data`](#scannerdata) with the type `ocr` and reaches the page with `source: "ocr"`.
The camera settings `continuous`, `duplicateDelayMs`, `beep`, `vibrate`, `torch`, `zoom` and
`timeoutSeconds` apply in text mode as well.

| Field | Default | Meaning |
|---|---|---|
| `enabled` | `true` | Text recognition is offered (switch on the camera screen, menu, JS bridge) |
| `mode` | `pick` | `pick`: the recognised lines inside the frame are shown as yellow boxes, tap one to take it. `pattern`: the first line inside the frame that fully matches `pattern` is taken by itself |
| `pattern` | `null` | Java regular expression the whole (cleaned) line must match. Required for `pattern`; in `pick` mode it limits the lines offered |
| `startInOcr` | `false` | The camera opens in text mode instead of barcode mode |
| `confirmReads` | `2` | `pattern` mode: the same text must be read in this many frames in a row (1–5) – OCR misreads single characters more often than a barcode decoder |
| `minLength`, `maxLength` | `0` | Accepted line length after the clean-up (0–999, 0 = no limit) |
| `charset` | `any` | Clean-up of each line before length and pattern: `any` (spaces collapsed), `digits` (only `0-9 , . -`), `alnum` (letters and digits), `upper` (letters and digits, upper case) |

Examples:

```json
"ocr": { "mode": "pattern", "pattern": "[A-Z]{2}\\d{6}", "charset": "upper" }
```

takes serial numbers like `AB123456` by itself (in JSON the backslash is written twice).

```json
"ocr": { "mode": "pattern", "pattern": "\\d{2}\\.\\d{2}\\.\\d{4}", "startInOcr": true }
```

reads a best-before date like `31.12.2027` as soon as the camera opens. A meter reading:
`{ "charset": "digits", "minLength": 4 }`.

## `scanner.nfc`

Reading NFC tags (badges, containers, storage locations) while the browser is in front, with
Android's reader mode – no other app gets the tag meanwhile. Only when the profile's scanner is
active and the device has NFC switched on (*Settings → profile → NFC* shows the state and opens
the system settings). The value goes through [`scanner.data`](#scannerdata) with the type `nfc` and
reaches the page like a scan with `source: "nfc"`.

| Field | Default | Meaning |
|---|---|---|
| `enabled` | `true` | Read NFC tags |
| `read` | `ndefOrUid` | `uid`: the tag ID. `ndef`: the text or link stored on the tag (NDEF Text, URI, `text/…` records). `ndefOrUid`: the stored text, the tag ID when there is none |
| `uidFormat` | `hex` | `hex`: upper-case hexadecimal (`04A23B7F`); `decimal`: the bytes as one unsigned number (`77740927`) |
| `uidReversed` | `false` | Reverse the byte order – many badge readers show the UID reversed |
| `uidSeparator` | `""` | Between hex bytes, e.g. `":"` → `04:A2:3B:7F` |
| `ndefRecord` | `first` | `first`: the first readable record; `allLines`: all readable records, one per line |
| `beep`, `vibrate` | `true` | Feedback for every tag read |

A tag without the data `read` asks for shows `IKB-0034`. Example for badge numbers as an
access-control reader prints them: `{ "read": "uid", "uidFormat": "decimal", "uidReversed": true }`.

## `scanner.queue`

Scans that arrive while the page cannot take them wait in a queue and are delivered afterwards,
one by one and in the order they were read – each with its own terminator key. Typical case: goods
receipt, the worker scans the next label while the form of the previous one is still being saved.
Without the queue that scan went into the old page (and was lost with the navigation), into the
wrong field, or nowhere. The queue covers every scan source (DataWedge, Honeywell, broadcast,
camera, NFC, OCR) and also pages with a `ScannerNavigate` meta tag or their own scan handler.

| Field | Default | Meaning |
|---|---|---|
| `enabled` | `true` | Use the queue. `false`: every scan goes to the page at once, as in earlier versions |
| `maxPending` | `20` | Scans waiting at most (1–200); one more is discarded (`IKB-0040`) |
| `timeoutMs` | `15000` | When the queue makes no progress for this long, the first waiting scan is discarded (`IKB-0041`) and the time starts again for the next one; 1000–120000. Counted from the last delivery (or from when the first scan of an idle queue arrived), not from when each scan was read |
| `navigationGraceMs` | `400` | After a terminator key: time for the form to start loading a page (0–5000). If none starts (single-page app), the page counts as ready again |
| `settleMs` | `200` | After a page has loaded: time for its own scripts, e.g. setting the focus, before the next scan (0–5000) |
| `waitForFieldClear` | `true` | After a scan with terminator key: as long as the focused field still ends with that scan (the page has not emptied it yet), the next scan waits instead of being appended. Turn it off for pages that never empty the field after sending and want scans appended |

**When the page is not ready.** A scan is delivered at once when the page is ready and nothing
waits – no extra delay. The page is *not* ready:

1. while a page loads – from the moment the WebView requests it (also a form sent with Enter) until
   its `DOMContentLoaded` handlers have run and its meta tags are read, plus `settleMs`. With
   injections or a bridge that are only added at the end of loading, until `onPageFinished`;
2. after a scan that was inserted and followed by terminator keys: until the navigation this
   started has loaded (rule 1), or `navigationGraceMs` if none starts;
3. while the page reports itself busy through the JavaScript API (`scanner.busy()` until
   `scanner.ready()`, at most a safety limit – [Web integration](web-integration.md#scan-queue));
4. while a scan is being delivered;
5. with `waitForFieldClear`, after a scan with terminator key: while that field still has the focus
   and its value still ends with the scan. This catches pages that save with JavaScript and empty
   the field only afterwards, without calling `scanner.busy()`. The check runs in the page right
   before inserting, together with the insertion. A field whose whole text is selected counts as
   free (the scan replaces it), and the first scan on a new page is never held back by it.

A scan that finds no focused text field is not discarded: it stays first in the queue and is tried
again every 250 ms until a field has the focus or the queue made no progress for `timeoutMs`
(`IKB-0041`); rule 5 is checked the same way. The scan event is dispatched only once per page, and
not before rule 5 lets the scan through. A scan handled by the page's own listener (`preventDefault()`)
starts no wait unless the page calls `scanner.busy()`; a `ScannerNavigate` script counts like a sent
form (rule 2).

**Never discarded silently.** Scans that cannot be delivered are discarded with the error tone
(`sounds.error`) and a message naming the value: queue full (`IKB-0040`), no progress for
`timeoutMs` (`IKB-0041`), the page was left – an error page appeared or a navigation outside the allow list was
blocked (`IKB-0042`) – or the session was closed, e.g. by a new configuration (`IKB-0043`). The scan
tone (`sounds.scanOk`) still plays as soon as a scan is read. While scans wait, a small number on
the scan button of the toolbar shows how many; pages ask `scanner.status()`.

Throughput: on a page that does not navigate (single-page app) with a terminator key, scans are
delivered at most every `navigationGraceMs` plus 50 ms per key, about two per second with the
defaults. Faster bursts wait in the queue; lower `navigationGraceMs` (or `0`) for pages that never
submit with the terminator key.

Edge cases: a form answered with a file download ends the wait at once. A form answered with
`204 No Content` (no new page) holds the queue for up to `timeoutMs`, because the WebView reports
no end for such a request; then the first waiting scan is discarded with `IKB-0041`. Navigations
that a service worker answers without a network request start the wait only when the new page
appears.

All fields are also in *Settings → profile → Scanner*.

## `scanner.data`

Formatting of the barcode text before it is entered – for every scan the app receives: camera,
Zebra DataWedge, Honeywell and the `BARCODE` broadcast. (Scans that another app types as
keystrokes never pass through the app.) The same fields exist in Industrial Keyboard.

| Field | Default | Meaning |
|---|---|---|
| `prefix` | `""` | Text before the code |
| `suffix` | `null` | Text after the code. Keys after the scan stay `scanner.terminator` |
| `trim` | `true` | Remove spaces and control characters at the start and end (not the GS separator) |
| `removeSpaces` | `false` | Remove all spaces |
| `case` | `none` | `none`, `upper`, `lower` |
| `stripLeading`, `stripTrailing` | `0` | Remove this many characters at the start / end (0–999), e.g. a check digit |
| `replace` | `[]` | Replacements in order: `{ "find": "-", "with": "" }`; with `"regex": true` `find` is a Java regular expression and `with` may use `$1`. A literal `$` is written `\\$` in JSON, a backslash `\\\\`; a reference to a group `find` does not have is refused on import |
| `gs1` | `hri` | Camera only: GS1 codes as `(01)…(10)…` (`hri`) or raw with the group separator GS, U+001D (`raw`) |
| `gsReplacement` | `null` | Replaces the GS separator in every scan, e.g. `""` (remove) or `"|"`; `null` keeps it |
| `rules` | `[]` | Rules per code, see below |
| `unmatched` | `send` | When `rules` exist and none matches: `send` (with the settings above) or `drop` |

Order: GS replacement and trim → strip → remove spaces → replace → case → prefix and suffix. A
code with nothing left is dropped. On the device, *Settings → profile → Scan data* offers every field
except `replace` and `rules`.

**Rules** – the first rule whose conditions all match a code decides; its fields override the
ones above for that code, fields left out keep them:

```json
{ "name": "GTIN", "symbologies": ["ean13", "upca"], "minLength": 0, "maxLength": 0,
  "startsWith": "", "pattern": "", "action": "send",
  "prefix": null, "suffix": null, "case": null, "stripLeading": null, "stripTrailing": null,
  "removeSpaces": null, "replace": null }
```

Conditions: `symbologies` (names as above; a code whose type is unknown matches only rules
without `symbologies`), `minLength`/`maxLength`, `startsWith`, `pattern` (Java regular expression
that has to match the whole trimmed text). `action`: `send` or `drop`. A code the rules drop is
not entered; the camera ignores it and keeps looking. The type is known for DataWedge, Honeywell and
the camera; a scanner app with the generic broadcast has to send a DataWedge label type, one of the names
above or an AIM identifier (`]C1`). `]E0` alone stands for EAN-13, UPC-A and UPC-E – there the number of
digits decides.

### Examples

Rules can also name `ocr` (text recognition) and `nfc` (NFC tags) in `symbologies`.

Strip the check digit of EAN-13 codes, leave everything else as it is:

```json
"data": { "rules": [ { "symbologies": ["ean13"], "stripTrailing": 1 } ] }
```

Accept EAN-13 only, ignore every other code:

```json
"data": { "rules": [ { "symbologies": ["ean13"] } ], "unmatched": "drop" }
```

GS1 codes (e.g. GS1 DataMatrix with batch and expiry date) read raw by the camera, with the
group separator turned into a tab character. The browser inserts the text as it is – a tab
character inside a field does not move on to the next field, so the page has to split the value;
`"|"` instead of `"\t"` may be easier for the page:

```json
"data": { "gs1": "raw", "gsReplacement": "\t" }
```

## Resources

```json
"resources": {
  "sap.css":  { "text": "input { min-height: 44px; font-size: 18px; }" },
  "logo.png": { "base64": "iVBORw0KGgo..." }
}
```

Resources are shared by all profiles. They are referenced as `res:<name>` and available to
pages at `https://appassets.androidplatform.net/res/<name>` (e.g. images in injected CSS).
Names may contain folders (`css/a.css`), but no `..`.

## Custom design

![Default design and custom branding](images/branding.png)

Three levels:

1. **Branding** (`global.branding`) – title, subtitle, logo and brand color of the start
   screen; the color also applies to the settings and error pages.
2. **Profile color** (`profiles[].color`) – tints the profile card, toolbar and menu of
   that web app, so people can see at a glance where they are.
3. **Injections** – fine-tuning of the web app itself (font sizes, buttons, banners).

Without an MDM the design can also be set right on the device: **Settings → Design**
(title, brand color from a palette or as a hex value, logo from an image file). Text and
icon colors adapt automatically – even light brand colors stay readable.

<p>
  <img src="images/screen-color-picker.png" width="260" alt="Pick the brand color">
  <img src="images/screen-profile-editor.png" width="260" alt="Profile with its own color">
</p>
