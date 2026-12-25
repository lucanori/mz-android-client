# Macchina Zero for Android

An unofficial, fully native Android client for [Macchina Zero](https://macchinazero.com), built with Kotlin and Jetpack Compose. Inspired by the excellent [mz-app](https://github.com/n3d1117/mz-app) for iOS/macOS. This project is independent of the site's maintainers.

## Install

Download the signed APK and its SHA-256 checksum from [Releases](https://github.com/lucanori/mz-android-client/releases). Android 8 (API 26) or newer. Application ID: `io.github.lucanori.mzandroidclient`. Android may ask permission to install from the app that opened the APK. Updates use the same release signing key.

## What works

- Native top/latest stories, comments, community directory, search and discussion threads.
- Nested comments, text formatting and safe links, native profile and signed-in feed views.
- Existing-account sign-in using an access key, sign-out, server-authorized voting, bookmarks and named replies. Cost-bearing actions require explicit confirmation.
- Opt-in local unread-reply notifications. Off by default. When enabled, one best-effort WorkManager check every 15 minutes, with connected network and battery-not-low constraints, a 12-second deadline and only the first unread page. No retry bursts, background service, push provider, mining or automatic read receipts. Android may delay the check under Doze and battery policy. If several replies arrive at once, one generic notification opens the inbox; older unread replies remain accessible by opening the inbox. Notification content is hidden on the lock screen.
- System light/dark theme, original site's pixel art, and standard Android controls.

The app reads the actual site's HTML and submits its existing authenticated forms, rather than inventing an API or embedding a browser. External links open in your chosen browser. The access key is not stored; the session cookie is encrypted using Android Keystore and local account state is not backed up. No telemetry or third-party notification service.

## Scope of the first release

This is an initial implementation, not a feature-complete replacement for the site or the iOS app. Story submission, anonymous replies, reactions, chat, mining, account registration/recovery/editing and moderation are not yet native workflows. Use the website for these actions. There is no permanent offline cache or instant push. Server-side restrictions, posting policy, and rate limits always apply.

## Build from source

JDK 17, Android SDK Platform 36 and Build Tools 36.0.0.

```sh
./gradlew :core:test :app:lintDebug :app:assembleDebug
```

Debug builds have a different application ID and are not release updates. For a build-from-source distribution using its own signing infrastructure (including F-Droid), `./gradlew :app:assembleRelease` produces an unsigned APK when no distribution signing variables are present. No proprietary SDK or Google Play Services requirement. The project includes Fastlane metadata; it has not been submitted to F-Droid.

A maintainer updates `version.properties` (monotonically increasing versionCode), commits, and creates the matching tag `v<versionName>` on a commit reachable from `main`. GitHub Actions verifies tests/lint/build, runs a deterministic native UI fixture on an official Android emulator, and publishes a signed APK with checksum directly to GitHub Releases. Release signing must use one stable, securely backed-up key; required repository secrets are `MZ_KEYSTORE_B64`, `MZ_KEYSTORE_PASSWORD`, `MZ_KEY_ALIAS`, `MZ_KEY_PASSWORD`. The distribution key is a PKCS#12 keystore (same key and store password). Release builds fail if signing is not configured. Do not commit keys.

## License and credits

MIT. The original [Macchina Zero server](https://github.com/antirez/macchinazero) by Salvatore Sanfilippo is also MIT; original site artwork is reproduced with its license and attribution. Native client architecture and protocol research were inspired by Ned's MIT-licensed [mz-app](https://github.com/n3d1117/mz-app). See [artwork provenance](artwork/README.md) and the separate upstream license notices in `licenses/`. This app is not affiliated with either upstream author.
