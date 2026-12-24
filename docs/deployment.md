# Deployment

How the app and its configuration get onto the devices. The configuration is always the
same JSON file ([reference](configuration.md), [templates](../examples)) – only the
transport differs.

| Method | Suited for | Configuration |
|---|---|---|
| [Managed configuration](#managed-configuration-all-emms) | SOTI, Intune, Workspace ONE, … (Android Enterprise) | key `config_json` |
| [Configuration file](#configuration-file) | SOTI File Sync, Zebra StageNow/MX, adb | `industrialkioskbrowser.json` |
| [Broadcast intent](#broadcast-intent-stagenow-adb) | Zebra StageNow (Intent CSP), scripts, adb | extra `config` |
| [QR code](#qr-code) | single devices, testing | JSON inside the QR code |

Package name: **`de.ictbaden.industrialkioskbrowser`**

> **Always set an admin password** (`global.adminPassword`, managed configuration key
> `admin_password` or *Settings → Admin password*). Without one, the settings are open on the
> device, and on an EMM-managed device **every app** may replace the configuration with the
> `INSTALL_CONFIG` broadcast (see [Broadcast intent](#broadcast-intent-stagenow-adb)).
> Use at least 10 characters. After 5 wrong passwords, broadcasts (and, counted separately,
> app-folder files) are refused for 15 minutes.

> **Coming from Pforte or EnterpriseBrowser?** Industrial Kiosk Browser is the same app under a new name and package
> name (`de.ictbaden.industrialkioskbrowser` instead of `de.ictbaden.pforte` or `de.ictbaden.enterprisebrowser`). Android and the EMM treat it
> as a new app: distribute Industrial Kiosk Browser, roll out the configuration again (the JSON format is
> unchanged; rename the file to `industrialkioskbrowser.json`), then remove the old app. Broadcast actions,
> the JavaScript API (`window.IndustrialKioskBrowser`, event `industrialkioskbrowser:scan`), the DataWedge profile name and
> the error codes (`IKB-…` instead of `PFT-…`/`EB-…`, same numbers) changed with the name.

## Managed configuration (all EMMs)

The app ships a schema that every EMM with Android Enterprise support shows:

| Key | Type | Effect |
|---|---|---|
| `config_json` | String | **Complete configuration** (contents of a JSON file from `examples/`). Takes precedence. |
| `start_url` | String | Simple mode: creates a profile "managed" that opens on start |
| `allow_list` | String | Hosts that profile may open, separated by commas or line breaks, e.g. `wms.example.com, sso.example.com`; written like the entries of [`allowList`](configuration.md#allowlist-entries). Only together with `start_url` (since 1.1.0). **Without it every host is allowed.** |
| `profile_name` | String | Name of that profile |
| `kiosk_mode` | Bool | Toolbar and system bars hidden, exit hidden. It does not limit where links lead – set `allow_list` as well |
| `admin_password` | String | Sets the admin password |

The values are applied when the app starts, whenever you return to the profile list and,
while a profile is open, as soon as the MDM changes them. An open profile whose settings changed
starts again with the new configuration. Errors (e.g. invalid JSON, or an entry of `allow_list` that
cannot be read) are shown in the app under **Settings → Last provisioning error**; the configuration
from before then stays in force.

The console of the EMM only shows a new key such as `allow_list` once it knows the version of the app
that brought it. A device that still runs an older version ignores the key.

## SOTI MobiControl

Menu names differ between MobiControl versions and device management modes
(Android Enterprise or Android+). The flow:

1. **Upload the app** – add the APK from the [releases](../../../releases/latest) to the app
   catalog as an enterprise app (or as a package) and assign it to the devices.
   Since version 0.2.0 the APK contains PNG icons, so MobiControl shows the app icon.
2. **Configuration – option A, managed configuration** (Android Enterprise):
   open the app configuration of the enterprise app and paste the contents of the JSON
   file into `config_json`.
3. **Configuration – option B, file** (e.g. Android+ with the Zebra agent):
   put `industrialkioskbrowser.json` into `/enterprise/usr/` on the device with File Sync or a
   package (Zebra; survives an enterprise reset).
4. **Kiosk** – allow Industrial Kiosk Browser as the only app in a lockdown/kiosk profile. Under
   Android Enterprise (dedicated device) the app then starts in lock task mode
   automatically. Also set `global.hideExit` in the configuration
   ([template](../examples/kiosk-single-app.json)).
5. **Check** – open the app on a device: the profiles from the configuration appear on the
   start screen, and a profile with `launchOnStartup` opens right away.

## Microsoft Intune

1. On Android Enterprise devices the app has to be provided through **managed Google Play**.
   Use the [listing of ICT Baden](https://play.google.com/store/apps/details?id=de.ictbaden.industrialkioskbrowser) (approve it for your organisation in managed Google
   Play). **Do not upload the APK as your own private app:** package names are unique in all of
   Google Play, so your upload would take `de.ictbaden.industrialkioskbrowser` for your
   developer account. See [Google Play](play-store.md) for how the listing is maintained.
2. Create an **app configuration policy** (managed devices), use the configuration designer
   and set `config_json` or `start_url` etc.
3. For kiosk use: enroll the device as a *dedicated device* and allow the app as the only
   app in the kiosk profile.

## VMware Workspace ONE / other EMMs

Add the app as an internal app or through managed Google Play and set the keys from the
table above in the **app configuration**. Every EMM that supports Android managed
configurations shows the schema automatically.

## Zebra StageNow / MX

- **Install the app:** AppMgr CSP with the APK.
- **Configuration as a file:** FileMgr CSP, target `/enterprise/usr/industrialkioskbrowser.json`.
- **Configuration via intent:** Intent CSP, *send broadcast* with
  action `de.ictbaden.industrialkioskbrowser.action.INSTALL_CONFIG`,
  package `de.ictbaden.industrialkioskbrowser`, string extra `config` (JSON) and string extra
  `admin_password` – see [Broadcast intent](#broadcast-intent-stagenow-adb) for when it is needed.
  Without an EMM the configuration file above is the simpler way.
- **Scanner:** on first start the app creates a DataWedge profile "Industrial Kiosk Browser".
  Decoders (symbologies, lengths, illumination …) can then be tuned with the DataWedge
  CSP or in the DataWedge app – the app does not overwrite them.

## Configuration file

The app reads `industrialkioskbrowser.json` from

1. `Android/data/de.ictbaden.industrialkioskbrowser/files/` (app folder; exists after
   the app has been started once)
2. `/enterprise/usr/` (Zebra, persistent; survives an enterprise reset)

A file is applied as soon as its timestamp or size changes – when the app starts, when you
return to the profile list or to an open profile, and within about five seconds while a profile
or (since 1.1.0) the profile list is open. An open profile whose settings changed starts again with
the new configuration. On the profile list, a profile with `launchOnStartup` in it opens by itself if
none has been opened that way since the app was started.

Both folders are checked like a broadcast, because other apps can write into them: the app
folder before Android 11 (any app with storage permission), `/enterprise/usr/` on every Android
version – Zebra leaves it writable for all apps (`drwxrwxrwx`, checked on Android 15).

- Once an admin password is set, the file must contain it in plain text as
  `global.adminPassword`. It proves the file comes from the administrator; it never replaces
  the password that is set. Exported configurations contain only the hash – add the plain
  password before pushing them.
- The app **deletes** a file with a plain `adminPassword` or `exitPassword` after reading it, because
  other apps could read the password there – since 1.1.0 also when the file is refused (invalid, wrong
  password). The error under *Settings → Configuration* then ends with "the file was deleted, it
  contained a plain password": correct the file and send it again. A file that is not valid JSON is only
  deleted once it has not changed for 30 seconds, it may still be arriving.
- Without an admin password a file in the app folder is accepted on EMM-managed devices and from
  Android 11 on (there only adb, i.e. someone with the unlocked device on USB, can write into the
  folder). On unmanaged Android 8–10 devices set a password first or use `/enterprise/usr/`.
- Without an admin password a file in `/enterprise/usr/` is always accepted: that is the first
  provisioning with StageNow. **Let this first file set the admin password** – from then on no
  other app can replace the configuration.
- A file in `/enterprise/usr/` that should stay on the device (to configure the app again after
  an enterprise reset) carries `global.adminPasswordHash` instead of the plain password. It is
  applied while no password is set, which is the state after the reset, and is not deleted. Use
  `global.exitPasswordHash` in it as well (export the configuration to get both hashes); a plain
  `exitPassword` stays readable there and is pointed out in the notes on the configuration.

A refused file is shown under **Settings → Configuration** and is only read again when it
changes (a file that arrives while wrong passwords have locked the check is read once the
lock has expired) or after an [update of the app](#after-an-update-of-the-app).

> **Changed in 1.0.0:** files in `/enterprise/usr/` used to be trusted, were applied without
> the admin password and could replace it. A staging job that updates the configuration there
> now has to add `"adminPassword": "<current password>"` under `global`.

```bash
adb push examples/sap-its-mobile.json \
  /sdcard/Android/data/de.ictbaden.industrialkioskbrowser/files/industrialkioskbrowser.json
```

## Broadcast intent (StageNow, adb)

Any app on the device can send this broadcast, and Android does not tell the browser which one
did. So it is only accepted

- with the admin password in the string extra `admin_password`, once a password is set, or
- while no admin password is set: only on a device managed by an EMM (the app has a managed
  configuration, or the device or work profile has an owner, i.e. Android Enterprise).

On an unmanaged device without a password the broadcast is refused (shown under
**Settings → Configuration**). After 5 wrong passwords in a row, broadcasts are refused for
15 minutes, even with the right password. Any app can trigger this lock; configuration files
and the managed configuration are not affected by it. Set an admin password first – in the app, in the configuration file
or with the managed configuration key `admin_password` – or use the configuration file.

```bash
adb shell "am broadcast \
  -a de.ictbaden.industrialkioskbrowser.action.INSTALL_CONFIG \
  -n de.ictbaden.industrialkioskbrowser/.provisioning.ConfigReceiver \
  --es config '{\"profiles\":[{\"name\":\"WMS\",\"startUrl\":\"https://wms.example.com\"}]}' \
  --es admin_password 'change-me'"
```

The double quotes around the whole command matter: `adb` hands it to the shell of the device, which would
otherwise remove the quotes of the JSON (`Invalid JSON`, result code 3). The compressed form
[`ICTZ1:…`](#qr-code) has no characters a shell changes and can stand there without any quotes.

Result code (for ordered broadcasts): `-1` = installed, `2` = refused (admin password
missing or wrong, locked after wrong passwords, or unmanaged device without a password),
`3` = invalid configuration. The result text of an installed configuration ends with
`; warnings: …` when it contains something the app does not know
([Notes](configuration.md#overview)). An open profile whose settings changed starts again right away.

## QR code

**Export:** *Settings → Export as barcode* shows the configuration of this device as a QR code,
ready to be scanned by the next device. Values that equal the defaults are left out (the import
fills them in again), so a typical configuration fits a small, easily scanned code. The code holds
whichever is shorter: the minified JSON or
the compressed form `ICTZ1:` followed by base64url (without padding) of raw DEFLATE of the JSON –
a shorter payload gives a coarser code that scans more easily from a screen. A QR code holds a little under 3 KB; when even the compressed configuration does not
fit (usually because of a logo or other resources), the app says so (`IKB-0104`) and offers the
JSON file instead. Like the JSON export the code contains the password hashes, never the
passwords.

**Import:** *Settings → Import from barcode* and scan the code – with the scan engine of the
device or with the camera. Every way of importing (barcode, file, broadcast, managed
configuration) accepts both plain JSON and `ICTZ1:`; the unpacked text may be at most 1 MB.

Making a code on a PC:

```bash
qrencode -r examples/minimal.json -o config-qr.png
```

or compressed, for longer configurations:

```bash
python3 -c "import sys,zlib,base64,json;j=json.dumps(json.load(open(sys.argv[1])),separators=(',',':')).encode();c=zlib.compressobj(9,zlib.DEFLATED,-15);print('ICTZ1:'+base64.urlsafe_b64encode(c.compress(j)+c.flush()).decode().rstrip('='))" config.json | qrencode -o config-qr.png
```

## After an update of the app

Every source is applied once, and again when it changes – not with every start, so that changes made on
the device stay. Since 1.1.0 the app also remembers when it did **not** understand all of a managed
configuration or a configuration file (refused as invalid, or an unknown field or value). The next
version of the app then applies the unchanged source once more. So a setting of a newer version can be
rolled out before the app itself is updated. A configuration that was understood completely is not touched
by an update.

- Coming from 1.0.x there is no such record yet: settings that are new in 1.1.0 and were distributed
  before the update only take effect when the configuration is changed or sent again.
- A file that stays on the device with `global.adminPasswordHash` is not applied again once an admin
  password is set, because it cannot prove that it comes from the administrator.

## Damaged configuration

The app keeps a second copy of its configuration (since 1.1.0; after an update from an older version from
the first start on). If the first one cannot be read when the app starts, the copy is used. If neither can be read,
the managed configuration and the configuration files that are still on the device are applied again. Both cases are
shown under **Settings → Last provisioning error**. A device that was set up by hand, or with a file that was deleted
because of its plain password, then has to be configured again. While the storage is full nothing of this can be saved,
and the app tries again with every start.

## Updates and signing

Android only installs an update if the new APK is signed with the same key as the installed one.
**Every release since 0.7.0, the rolling build `latest` and the version in Google Play carry the same
release key.** SHA-256 fingerprint of the certificate:

```
09ecfbc5891c919ce2262919b67ca83f15f2bcd4b7913ec9b14b7e6fc2935201
```

- An update installs over the version before and keeps the configuration. A device can also change
  between Google Play and the APK; Android only refuses a version older than the installed one.
- The app has to be installed anew, and configured again, only when it replaces one with another key or
  package name: a release build you signed yourself, or *EnterpriseBrowser* and *Pforte* from before 0.7.0
  (see [above](#deployment)). A debug build (`….debug`) is an app of its own next to the release.

### Verify a download

`SHA256SUMS.txt` is attached to every release. In the folder with the downloaded files:

```bash
sha256sum --ignore-missing -c SHA256SUMS.txt
gh attestation verify IndustrialKioskBrowser-<version>.apk -R ict-baden/industrialkioskbrowser
apksigner verify --print-certs IndustrialKioskBrowser-<version>.apk
```

The first command finds a damaged download. The second ([GitHub CLI](https://cli.github.com/)) proves that the
file was built by the workflow of this repository: APK and App Bundle since 0.8.0, SBOM and checksums since
1.1.0. The third (Android SDK, build-tools) prints the certificate; its SHA-256 digest has to be the one above.
