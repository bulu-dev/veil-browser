# Veil Browser

A private Android browser that is **always private, always locked** – and still keeps your session.

Normal incognito modes force you to close everything so nobody else sees it, and then you
have to sign in again everywhere. Veil works the other way round: your tabs and logins stay
exactly where you left them, but encrypted and only reachable with your **PIN or fingerprint**.

## Features

**Lock & encryption**
- PIN (4–12 digits) on first start, optional fingerprint unlock (Android BiometricPrompt, strong biometrics only)
- Auto-lock when leaving the app (immediately or after 15 s / 1 / 5 / 15 min) and when the screen turns off
- Growing wait time after 5 wrong PINs, optional erase after 10/15/20 wrong PINs
- Optional erase if Veil was not unlocked for 1/7/30 days
- Screenshots blocked and content hidden in the recent-apps view
- Incognito keyboard: asks the keyboard not to learn what you type (address bar and web pages)
- "Erase everything" and "Close tabs & clear data" (fire button)

**Privacy & blocking**
- uBlock Origin built in (ads, trackers, malware domains; filter lists configurable)
- Firefox Enhanced Tracking Protection (strict by default), total cookie protection
- HTTPS-only mode, secure DNS (Quad9, Mullvad, AdGuard, Cloudflare or custom)
- Global Privacy Control, fingerprinting protection, removal of tracking parameters from links
- No history, no search suggestions, no favicons fetched, no analytics, no Android cloud backup
- Pop-up blocker, autoplay-with-sound blocker, pages can never open other apps without your tap and confirmation

**Browser**
- Tabs with overview, background tabs, start page with bookmarks
- Bookmarks (edit, sort, search), downloads (kept inside Veil; open, share or save to device)
- Find in page, desktop site per tab, share, copy link, save page as PDF
- Long-press menus for links, images and media
- Full support for web dialogs: alerts, logins (HTTP auth), selects, date/time, color, file upload,
  camera/microphone/location requests (always asked, notifications never allowed)
- Light/dark/system theme, Material You colors, dark websites, address bar top or bottom, text size, forced zoom
- Choice of search engines (DuckDuckGo default, Brave, Startpage, Mojeek, Qwant, Ecosia, Google, Bing, custom)
- Opens links from other apps, "Share to Veil", text selection "Search with Veil"
- Update check against GitHub releases with in-app install

## Moving to another phone (end-to-end encrypted)

Settings › Data › **Export / move to another phone** creates one file that contains, as you choose:
open tabs (with their back/forward history), bookmarks, settings and **logins & site data**
(cookies, site storage, site permissions).

- The file is encrypted **on the old phone** with a password you choose
  (AES-256-GCM, key from PBKDF2-SHA256 with 600,000 rounds and a random salt) and is only decrypted
  **on the new phone**. You can send it any way you like – cable, cloud, messenger. Without the password it is useless.
- On the new phone: install Veil, set a PIN, then Settings › Data › **Import**, pick the file, enter the password and
  choose what to restore. If logins are included, Veil restarts once to apply them.
- Fingerprint keys never leave a device; turn fingerprint unlock on again on the new phone.
- Some sites (banks, for example) bind a login to a device and may ask you to sign in again.
- Bookmarks can also be exchanged with other browsers as an HTML file.

## What exactly is protected?

| Data | Where | Protection |
|---|---|---|
| Open tabs, tab history, bookmarks, download list | `files/vault/*.enc` | AES-256-GCM with a random data key. The data key is stored wrapped by your PIN (PBKDF2) **and** by a non-exportable Android Keystore key, so the files cannot be attacked off the device. Optional second copy wrapped by a fingerprint-bound Keystore key. |
| Cookies, logins, site storage | GeckoView profile in Veil's private app storage | Android app sandbox + Android file-based encryption. Not readable by other apps; only reachable in the UI after unlocking. |
| Downloaded files | `files/downloads` (private app storage) | Same as above. Invisible to other apps until you open/share/save them. |

Veil protects against people holding your phone and against other apps. It does not make you anonymous on the
internet (your provider and websites still see your IP address) and it does not protect against a fully
compromised (rooted) device.

If you forget the PIN, the data cannot be recovered – the only way back is erasing everything.

## Building

Requirements: JDK 17, Android SDK with platform `android-37.2` and build-tools 37.

```
./gradlew :app:assembleRelease      # signed if ~/.android-keys/veil-browser.properties exists
./gradlew :app:testDebugUnitTest    # crypto, transfer file, settings, update checks
```

Stack: Kotlin, Jetpack Compose (Material 3), GeckoView 161 (Firefox engine, arm64-v8a), AndroidX Biometric.

## Where the parts come from

- **Browser engine**: [GeckoView](https://mozilla.github.io/geckoview/) by Mozilla (MPL 2.0), downloaded from maven.mozilla.org by Gradle.
- **Ad blocker**: [uBlock Origin](https://github.com/gorhill/uBlock) by Raymond Hill (GPLv3), the unmodified signed
  release from addons.mozilla.org is bundled in `app/src/main/assets/ublock_origin.xpi` and installed on first start;
  Veil updates it once a day from addons.mozilla.org. To refresh the bundled copy:
  `curl -L -o app/src/main/assets/ublock_origin.xpi https://addons.mozilla.org/firefox/downloads/latest/ublock-origin/latest.xpi`
- **Icon**: hand-written vector (`res/drawable/ic_launcher_*.xml`), shield with keyhole.
- **UI icons**: Material Icons (Apache 2.0).

## License

Veil's own code: MPL 2.0. Bundled components keep their licenses (see above).
