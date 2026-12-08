# QRboard TV

Android TV keyboard with QR-assisted phone input, DPAD navigation, Russian and English layouts, cursor movement and text editing, and configurable transparency. Based on Android Open Source Project LatinIME and subsequent upstream modifications; copyright notices are retained in the source files and NOTICE. See LICENSE (Apache-2.0).

## Build

JDK 17, Android SDK 34, Android NDK r25c, Gradle Wrapper included. Set SDK and NDK paths in local.properties (not tracked). Run `gradlew.bat assembleRelease` on Windows or `bash gradlew assembleRelease` on Linux. The release is unsigned; sign with your own private key using Android SDK apksigner. Never commit the keystore or its password.

## Version 1.4 (42)

BACK closes the keyboard even with a paired phone: QR reconnection observes the visible editor and no longer opens the IME. The phone reconnects automatically when the TV opens the keyboard again. The clear-all icon uses a larger, thicker circle and cross; its 300 ms hold is unchanged. Initial D-pad focus is placed near the center of the active keyboard, with focus retained on existing keys across rebuilds where possible.

## Version 1.3 (41) — internal tested build

Explicit caret movement ends stale composing state before typing, selection tracks a fixed anchor and independent active endpoint in both directions, and DPAD focus remains on the originating cursor arrow after editing actions or keyboard rebuilds.

## Version 1.2 (40)

Standard QWERTY and East Slavic layout: `?123 | Language | . | , | Space | Left | Right | Enter`. Long OK enters the hinted alternate symbol. Existing arrow editing menus and QR reconnection retained. Independent keyboard and QR transparency controls. Square QR panel with rounded Scan Me / Connected status controls. The browser shows a red `Отключено` state when disconnected. Clear-all requires a 300 ms hold.

## Local testing

An APK signed with the original development key may update a previous test installation. The public release must use a separate private signing key. Android does not allow an update across unrelated signatures; a clean install is necessary in that case. Do not remove the old keyboard without enabling a fallback keyboard first.

LAN QR input uses HTTP; use a trusted network. Do not expose the port to the Internet. Password fields must not be shared. Verify this behavior on your device before release.
