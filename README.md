# Macchina Zero for Android

An unofficial, fully native Android client for [Macchina Zero](https://macchinazero.com), built with Kotlin and Jetpack Compose. Inspired by the excellent [mz-app](https://github.com/n3d1117/mz-app) for iOS/macOS. This project is independent of the site's maintainers.

## Install

Download the signed APK and its SHA-256 checksum from [Releases](https://github.com/lucanori/mz-android-client/releases). Android 8 (API 26) or newer. Application ID: `io.github.lucanori.mzandroidclient`. Android may ask permission to install from the app that opened the APK. Updates use the same release signing key.

## What works

- Native top/latest stories, comments, community directory, search and discussion threads, with compact mobile website-style feed rows and genuine score/bookmark controls. Share is available from the row menu; authorized Report links open the website without submitting a report.
- Native article detail and nested discussion layout, exact pre-wrap line breaks and safe inline formatting, compact thread/newest navigation, circular avatars and paid-comment review from an inline draft. Native profile and signed-in feed views.
- Existing-account sign-in using an access key, sign-out, server-authorized voting, bookmarks and named replies. Cost-bearing actions require explicit confirmation.
- A small mint download symbol in the header appears only when a verified newer stable GitHub APK release is known. The foreground app checks anonymous release metadata at most once per 24 hours (including failures), with no background job, authentication, download or automatic installation; tapping opens the fixed GitHub release page in your browser.
- Opt-in local unread-reply notifications. Off by default. When enabled, one best-effort WorkManager check every 15 minutes, with connected network and battery-not-low constraints, a 12-second deadline and only the first unread page. No retry bursts, background service, push provider, mining or automatic read receipts. Android may delay the check under Doze and battery policy. If several replies arrive at once, one generic notification opens the inbox; older unread replies remain accessible by opening the inbox. Notification content is hidden on the lock screen.
- Native Home chat (since 0.2): enter the authenticated room to read history, explicitly join for 1 streetcred for eight hours, and send messages. Long messages cost 3 streetcred and require a separate confirmation; no automatic renewal or mutation retry. The small Home chat dot reflects the site's public **activity** bit, not unread messages. It is sampled only when a fresh Home page is visible, never periodically outside chat. Chat reads use the site's cursor protocol only while the chat screen is foreground/RESUMED; leaving or backgrounding cancels in-flight calls and closes the chat connection pool, with no background chat job or socket. The transcript is memory-only. Existing reply notifications remain optional and separate.
- Mobile website-style three-row native header, real account avatar and streetcred, unread reply indicator, community destinations, compact tools and original pixel art. Miniere and Submit open the website; native story submission/mining are not yet supported. System, Light and Dark theme can be selected locally in the app.

The app reads the actual site's HTML and submits its existing authenticated forms, rather than inventing an API or embedding a browser. An explicit reader fetch may retry a brief connection failure up to twice (short backoff and a bounded request window), never authentication, rate-limit, TLS/protocol failures or any mutation. A failed navigation keeps the previous authorized display read-only and offers a retry of the requested destination; leaving the foreground stops additional attempts. External links open in your chosen browser. The access key is not stored; the session cookie is encrypted using Android Keystore and local account state is not backed up. No telemetry or third-party notification service.

## Current scope

This is not yet a feature-complete replacement for the site or the iOS app. Story submission and editing, anonymous replies, mining, account registration/recovery/editing and moderation are not yet native workflows. Comment reactions and editing eligible own comments are native; comment writing uses the site’s formatting syntax, with a local live preview when editing (code blocks are monospace; web syntax highlighting is not yet reproduced). Only an explicit Save publishes an edit, with no automatic retries. Home chat currently supports reading, history, joining and sending; chat reactions, threaded mention references, news announcements, mute-management and chat moderation/votes remain on the website. Current server-muted users are not rendered. Anyone in the room can save a copy; the app does not persist the transcript. Use the website for these actions. There is no permanent offline cache or instant push. Server-side restrictions, posting policy, and rate limits always apply.

## Build from source

JDK 17, Android SDK Platform 36 and Build Tools 36.0.0.

```sh
./gradlew :core:test :app:lintDebug :app:assembleDebug
```

Debug builds have a different application ID and are not release updates. For a build-from-source distribution using its own signing infrastructure (including F-Droid), `./gradlew :app:assembleRelease` produces an unsigned APK when no distribution signing variables are present. No proprietary SDK or Google Play Services requirement. The project includes Fastlane metadata; it has not been submitted to F-Droid.

A maintainer updates `version.properties` (monotonically increasing versionCode), commits, and creates the matching tag `v<versionName>` on a commit reachable from `main`. GitHub Actions verifies tests/lint/build, runs a deterministic native UI fixture on an official Android emulator, and publishes a signed APK with checksum directly to GitHub Releases. Release signing must use one stable, securely backed-up key; required repository secrets are `MZ_KEYSTORE_B64`, `MZ_KEYSTORE_PASSWORD`, `MZ_KEY_ALIAS`, `MZ_KEY_PASSWORD`. The distribution key is a PKCS#12 keystore (same key and store password). Release builds fail if signing is not configured. Do not commit keys.

## License and credits

MIT. The original [Macchina Zero server](https://github.com/antirez/macchinazero) by Salvatore Sanfilippo is also MIT; original site artwork is reproduced with its license and attribution. Native client architecture and protocol research were inspired by Ned's MIT-licensed [mz-app](https://github.com/n3d1117/mz-app). See [artwork provenance](artwork/README.md) and the separate upstream license notices in `licenses/`. This app is not affiliated with either upstream author.
