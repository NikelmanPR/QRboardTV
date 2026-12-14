# QRboard TV 1.8

Current voice usage and checks are documented in [README](README.md) and [VOICE_TESTS_RU](VOICE_TESTS_RU.md). The following notes describe earlier milestones.

# QRboard implementation status

## Source baseline
- Base: supplied AOSP/Lineage LatinIME source tree.
- Android Gradle Plugin: 8.1.2; compileSdk/targetSdk: 34; minSdk: 31.
- Internal Java namespace remains `com.android.inputmethod.latin`.
- Installable application ID is `com.qrboard`.
- Visible app and IME labels are QRboard / QRboard Settings.

## QRboard TV 0.4 — TV remote long-press and additional symbols
- Remote OK (`KEYCODE_DPAD_CENTER`) is treated as a press/release gesture.
- A short OK activates the selected main-keyboard key on key-up.
- Holding OK for 550 ms opens the existing AOSP More Keys popup when the selected key has additional symbols.
- The popup has its own DPAD selection highlight and directional navigation.
- OK selects the highlighted additional symbol and sends it through the normal AOSP more-key input path, including output-text variants.
- BACK closes only the additional-symbol popup; a subsequent BACK closes the IME.
- The long-press timer is cancelled when the input view or IME window closes.
- Package remains `com.qrboard`; versionCode 32 and versionName 0.4 allow an in-place update over 0.3.

## QRboard TV 0.5 — cursor navigation and text editing
- Added LEFT and RIGHT cursor keys to the bottom keyboard row, between the language-switch key and the space bar where the language key is present.
- Cursor keys are also present in the symbols and shifted-symbol layouts, and in the PC keyboard bottom row.
- A short OK on LEFT/RIGHT moves the editor cursor by one Unicode code point.
- A normal cursor move collapses an existing selection to the appropriate edge before moving.
- Holding OK for the existing 550 ms on either cursor key opens an AOSP More Keys action popup.
- Popup actions: Select, Select All, Copy, Cut, Paste, and Cancel Selection.
- Select enters a selection-extension mode; subsequent LEFT/RIGHT key activations extend the current selection using the editor selection endpoints.
- Copy/Cut first use the editor's standard context-menu action; a clipboard fallback is provided when the editor does not handle it.
- Paste first uses the editor's standard paste action; a system ClipboardManager fallback is provided.
- BACK dismisses the action popup first. A subsequent BACK cancels selection-extension mode and collapses the selection without hiding the keyboard.
- QRboard editing key codes are handled before the normal text-input transaction and do not change the keyboard shift state.
- Package is `com.qrboard`; versionCode 33 and versionName 0.5 allow an in-place update over 0.4.

## Still pending
- User testing on the Xiaomi Redmi TV X85 2026 is required for cursor movement in different editors, selection direction changes, and copy/cut/paste behavior.
- QR panel, local HTTP pairing, configurable 3–5 rows, quick-insert dictionary, and backup/restore remain separate implementation work.

## Validation status
- Modified XML resources were parsed successfully.
- Key-code names and values were checked for one-to-one mapping.
- Source-level checks were performed for the new editing flow.
- This package has not been compiled with the user's Windows Android SDK/NDK and is not represented as a verified APK.

## QRboard TV 0.6 — embedded QR input and field controls
- The keyboard frame is now a horizontal container: embedded QR panel on the left, the existing suggestion strip and keyboard in the right-hand column.
- QR pairing uses a per-input-session random token and an HTTP endpoint on TCP port 8766. The server is started only while a supported, non-password editor is active and is stopped when the IME input view/window finishes.
- Password, visible-password, web-password, numeric-password, and TYPE_NULL editors do not expose the QR session.
- The phone page supports live text replacement, bidirectional cursor and selection-range synchronization, insert, delete, clear, and the editor action button. The page polls editor state and posts edits back to the active InputConnection.
- QR panel width is configurable in Preferences (18–30%, default 22%); the QR module can be disabled to restore full keyboard width.
- Added a red full-field-clear key with a white circled-X glyph immediately after Backspace. On Android TV the key only acts when OK is held for 200 ms; a short OK press is ignored. Existing 550 ms More Keys behavior remains unchanged for all other keys.
- The suggestion strip is set to GONE when both the voice-input key and auto-correction are disabled.
- Version is `0.6`, versionCode `34`, applicationId `com.qrboard`, target ABI `armeabi-v7a`.

## QRboard TV 0.6 validation notes
- XML resources and AndroidManifest.xml were parsed successfully.
- Source-level checks were performed for the new QR server, input sink, layout, settings, key-code mapping, and TV hold behavior.
- The build has not been run in this Linux working environment because the user's Android SDK/NDK are Windows-local. The included Windows deployment script runs Gradle, verifies package/version/ABI, installs through the already-active ADB session, and copies the report to the clipboard.
- Practical verification is still required on the Xiaomi Redmi TV X85 2026, especially QR camera scan, phone-to-TV editing in Lampa/WebView, TV-to-phone cursor updates, and the 200 ms clear-key hold.


## QRboard TV 0.6 (test)
- Embedded local QR input panel, phone web UI and text/cursor synchronization.
- Clear-all key requires 200 ms TV OK hold; red circled cross.
- Hide top strip when both voice input and autocorrection are disabled.
- QRboard TV app and IME labels in all locale variants; original QRboard icon.
- Source syntax and resource XML validation only; APK compilation and device tests pending.


## QRboard TV 0.7 — QR panel and long-press refinements
- Scan Me control is fixed to the same 116dp width as the QR image, with a 34dp height and no horizontal padding to prevent clipping.
- Full-field-clear key uses the normal functional-key background when idle (matching Backspace); DPAD focus/press changes it to red with a white circled-X glyph. The 300 ms hold remains unchanged.
- The former “Show long-press key hints” checkbox now controls actual alternate-symbol More Keys behavior. The persisted preference key is retained for upgrade compatibility.
- Disabling the option suppresses alternate-symbol popups and their hint labels for touch and TV DPAD, while preserving unrelated long-press actions on keys without alternate symbols.
- Existing top-strip behavior remains: it is hidden when both voice input and auto-correction are disabled.
- Version: versionCode 35 and versionName 0.7.
- Source validation only; Windows Gradle build and TV verification are pending.


## QRboard TV 0.8 — phone editor actions, session recovery, and UI responsiveness
- The phone page's primary button now mirrors the active editor action: custom action labels, Go, Search, Send, Next, Done, Previous, or Enter. It dispatches the same `InputConnection.performEditorAction` behavior as the AOSP action key; when the editor explicitly requests no action, it sends a regular Enter key event. The IME no longer unconditionally hides itself for the phone button.
- The phone page requests the active editor/IME to be shown when it reconnects. A hidden input session remains available for up to 120 seconds after the IME window is hidden, allowing a refreshed browser page to reconnect and request the keyboard again. A new input field or finished input still invalidates the old session.
- QR bitmap encoding and pixel generation run on a dedicated background executor, avoiding QR rendering work on the keyboard UI thread.
- The QR panel adapts its QR image and caption sizes to the available vertical height, including compact four-row keyboard layouts. The Scan Me caption uses a fixed, matching width and disables font padding to prevent bottom clipping.
- DPAD focus remains on the language-switch key when the keyboard is rebuilt after changing language.
- Version: `versionCode 36`, `versionName 0.8`, applicationId `com.qrboard`; intended for in-place upgrade over the deployed 0.7 build.
- Validation in this package: Java source-level checks and XML parsing. APK compilation and device behavior must be verified using the included Windows build/deploy script and the already-connected TV.


## QRboard TV 1.0 — stable pairing and seamless panel join
- QRboard panel uses rounded left/outside corners only; right corners are square where the panel adjoins the keyboard.
- Pairing credential is generated once and stored in the app's private default SharedPreferences. Per-server session IDs remain separate and continue guarding stale callbacks.
- Safe editor transitions no longer stop the HTTP server immediately. Finishing an input schedules the existing 120-second grace stop; a new safe editor cancels it. Unsafe/password editors still stop the server.
- Server restarts reuse the persistent pairing credential, so an already paired browser page can reconnect without another QR scan. A new QR scan is required once after upgrading from 0.8 because 0.8 used volatile per-session tokens.
- Phone page keeps a local draft during temporary disconnection, automatically retries state/focus, reconnects on page show/online/visibility return, and restores the active editor when it becomes available.
- Enter sends the editor action and does not immediately pull from a field that may be closing; reconnect polling resumes after a short transition delay.
- Invalid pairing errors are localized and explain that the current QR code must be scanned.
- Stable release: versionCode 37, versionName 1.0, package com.qrboard.
- Static source/XML checks completed; Windows Gradle build and TV runtime validation remain to be performed by the deployment script.


## QRboard TV 1.1 final candidate (versionCode 39)
- Standard QWERTY and East Slavic lower row now places language before period and comma.
- Existing split layouts retained.
- Public source excludes signing keys. Unsigned release built locally, then signed with private key.
- Full Android build and TV testing required before publication.


## QRboard TV 1.2 — connection status and final QR panel polish
- Phone browser displays the concise red status `Отключено` when the TV connection is unavailable; successful connection and synchronization statuses return to the normal green text style.
- Full-field clear now requires a 300 ms TV OK hold.
- `Scan Me` and `Connected` status controls use rounded 10 dp backgrounds, restored from the previous rounded status treatment. The QR panel container itself remains square with no rounded corners.
- Version: `versionCode 40`, `versionName 1.2`, package `com.qrboard`.
- Static source/XML checks only; Windows Gradle build, signed APK verification, and TV runtime testing are required.

## QRboard TV 1.3 (test candidate)

- Reset the composing state and editor caches for manual cursor/selection operations; suppress pending recorrection until typing resumes.
- Track the active selection endpoint independently of Android's normalized range. Move by Unicode code points; use selected text for shrinking and outer surrounding text for extending when full text is unavailable.
- Preserve the originating arrow focus on keyboard rebuild and after editing actions; do not reset focus for same-editor restarts.
- Android build and device validation still required.

## QRboard TV 1.4 (42)

- Passive QR reconnect; legacy focus requests are acknowledged without opening the IME. Hidden input operations fail rather than report success.
- Initial DPAD highlight near the center; existing key focus retained on layout rebuilds.
- Clear-all icon drawn with proportional bold strokes; 300 ms hold unchanged.
- Public signing certificate unchanged. Hardware testing required before publication.


## QRboard TV 1.5 — typing assistance and suggestion D-pad navigation

- Added the master `Помощь при вводе` preference (default ON); existing AOSP sub-options remain persistent and default ON. The master preference gates suggestions, auto-correction, bigram prediction, contact-name dictionary use, and personalization without erasing individual sub-option choices.
- Kept the microphone setting and its existing suggestion-strip affordance unchanged. When typing assistance is disabled but the microphone key is enabled, the strip remains available for the microphone only.
- Reused the existing AOSP dictionary, suggestion generation, auto-correction, personalization, and next-word prediction engines; no network or AI service is introduced. Password/no-learning restrictions remain in force.
- Android TV DPAD UP from the keyboard's top row enters the suggestion strip; LEFT/RIGHT selects among available suggestions, DOWN returns to the keyboard, and OK picks the highlighted suggestion.
- After any manual suggestion pick, the keyboard DPAD highlight is reset to the geometric center of the active keyboard.
- Added pure Java tests for LTR/RTL suggestion navigation and sparse suggestion slots.
- Version: `versionCode 43`, `versionName 1.5`, package `com.qrboard`.
- Source/resource validation is required; Windows Gradle build, signed APK verification, and Xiaomi TV runtime testing remain pending.


## QRboard TV 1.5 validation

- XML resources: 1,469 files parsed successfully.
- Existing cursor/selection math: 43 standalone Java assertions passed.
- New suggestion D-pad position logic: 11 standalone Java assertions passed for LTR/RTL, center selection, sparse suggestions, and boundaries.
- Existing QR passive reconnect test: Node.js test passed.
- Publication manifest: 14 changed source files, SHA-256 checked. No keystore, APK, local.properties, build output, or local logs are included.
- Android Gradle build, production signing, and physical Xiaomi Redmi TV testing must be performed on the user's Windows environment before release.
