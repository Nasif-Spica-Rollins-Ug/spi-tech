# Abbie Companion for Android

A native Android companion for the existing Spi_tech / Abbie system. Initial target: Sharp A001SH running Android 10 (API 29).

## Current foundation
- Native Kotlin Android application skeleton.
- Android 10 minimum SDK.
- Permission status screen and user-initiated permission requests for location, contacts, camera and microphone.
- Shortcuts to Android notification-listener and accessibility settings.
- No remote-control endpoint, pairing secret, background collection or device-data upload is enabled in this foundation build.

## Build a debug APK
With JDK 17 and Gradle 8.9+ installed:
```sh
gradle assembleDebug
```
APK output: `app/build/outputs/apk/debug/app-debug.apk`.

## Planned stages
1. Device identity, secure pairing and revocation.
2. Narrow authenticated device-command API and server-side authorization.
3. Battery, connectivity and on-demand location capabilities.
4. Explicitly enabled contacts, media and notification access.
5. User-visible foreground service and reliable remote command delivery.
6. Accessibility automation only for user-approved, supported workflows.

## Security
- Never embed server secrets or long-lived shared credentials in the APK.
- Use Android Keystore for per-install device keys.
- Pair with a short-lived, single-use code displayed by the Android app.
- Authenticate and authorize every command; add expiry, nonce/replay protection and audit records.
- Default to read-only capabilities.
- Require local confirmation for sending messages, deleting or sharing data, purchases and security-setting changes.
- Provide immediate pause, unpair and revoke controls.
- Never enable hidden recording or covert monitoring.

## Android platform constraints
Android 10 scoped storage prevents unrestricted filesystem access. Use Storage Access Framework and MediaStore rather than claiming full disk access. Background location needs a separate permission and remains subject to OS limits. Camera and microphone capture must be user-visible and obey Android background execution rules. Accessibility is not a general-purpose security bypass.
