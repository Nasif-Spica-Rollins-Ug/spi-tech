# Abbie Companion for Android

**Latest project version: Abbie 1.1.6 (versionCode 33).**

Abbie 0.9.8 packages the current Android companion update. Release builds retain the existing application ID and signing-certificate continuity check against the previously published installation so Android can install it as an update.

A native Android companion for the existing Spi_tech / Abbie system. Initial target: Sharp A001SH running Android 10 (API 29).

## Abbie 1.1.6 release highlights
- Removes Abbie's Android default-assistant registration, assistant shortcut entry points, always-listening startup, microphone permission and spoken TTS announcements.
- Keeps device monitoring, notification listening, battery/network/Bluetooth/flashlight events, call handling, app controls, and Mobile Data Guard.
- Existing spoken event announcements now trigger short nonverbal local sound cues; notification text remains available in Android notifications. No Android TTS engine or voice download is initialized.
- Adds independent notification and battery-tick sound-level controls.
- Fixes the Mobile Data Guard compile failure by relying on the VPN descriptor's blocking read behavior and closing the descriptor to release the packet reader.
- Keeps explicit-enable-only firewall startup and fail-open teardown on unexpected packet-reader termination.

## Abbie 1.1.4 release highlights
- Adds Mobile Data Guard as a permanent Settings category. It uses Android VpnService as an on-device packet sink: approved apps bypass the VPN while all other app traffic is blocked locally. Mobile data remains enabled; no traffic is uploaded to Spi_tech. The user must approve the VPN, and another active VPN must be disconnected.
- Provides an emergency unlock that stops the VPN and restores normal app networking. Protection is OFF by default and is not silently re-enabled after reboot.

## Abbie 0.9.8 release highlights
- Select from voices installed in Android Text-to-Speech; the chosen voice is saved and used by primary and fallback speech.
- Register Abbie as an Android voice assistant so supported assistant gestures and hardware shortcuts can invoke her after the user selects Abbie in Android settings. Actual A001SH key mapping remains firmware-dependent.
- Keep app controls organized in Settings categories, with a read-only Activity timeline for meaningful app events.
- Restore spoken hourly greetings with boot/time-change rescheduling and an inexact-alarm fallback when Android does not grant exact-alarm access.
- Add optional Abbie call handling when the user selects Abbie as the default phone app. Incoming calls offer answer, reject, or silence-ringtone actions; active calls offer hang-up and microphone mute controls. Voice commands are optional and on-screen buttons remain available.
- Caller-name lookup and spoken commands depend on their respective Android permissions; Android role selection and OEM background-launch policies apply.

## Current implementation
- Abbie 0.9.1 adds the Spi_tech Monitoring Centre: a live 3D-style activity chart, automatically loaded today/this-week/this-month totals, monthly trend analysis, recent operational event stream, connection state and independent Abbie/Spi_tech/backend/API version identification. No period-selection or manual-refresh buttons are required; the screen synchronises on app foreground and every 30 seconds while Abbie is active. Monitoring stores event metadata only; it never stores WhatsApp message contents, participant identifiers or chat identifiers.
- Abbie 0.9.3 replaces the portrait-led Home screen with a compact utility dashboard, groups Settings into focused categories, adds layout presets and interface scaling with a confirmed restore-to-default action, unifies the graphite visual palette and uses a dedicated monochrome notification icon.
- Abbie 0.8.6 Home redesign: the existing portrait now has state-aware breathing and head drift, with a face-detected eyelid blink overlay when eye landmarks can be located. The holographic scene, Earth and heart projections, Aura Controls, and tap-to-talk action remain in place.
- Offline event audio: short category-specific sound cues replace spoken announcements; Abbie does not start a speech engine or capture microphone audio.
- Abbie uses a graphite foundation with restrained teal, steel and ice-blue accent presets.
- App data and battery settings shortcuts: Abbie opens Android's own mobile-data and battery-usage screens instead of requesting the protected `PACKAGE_USAGE_STATS` permission, which release lint flags as system-only for this non-system app.
- Per-app battery-drain alerts are not fabricated: Android 10 does not expose reliable per-app battery consumption to ordinary apps through its public SDK. Abbie provides a shortcut to Android's own battery-usage screen instead.
- Native Kotlin Android application, minimum Android 10.
- Permission status screen and user-initiated permission requests for location, contacts and camera. Microphone permission is not requested.
- Shortcuts to Android notification-listener, accessibility and app battery settings.
- Device pairing through the existing Spi_tech server.
- A P-256 signing key pair is generated by Android Keystore; the private key is non-exportable and only the public key is sent to Spi_tech.
- The app displays an 8-digit pairing code valid for five minutes. The verified owner confirms it in their private WhatsApp chat with `!pair-device 12345678`.
- The app polls the pairing request using a separate 256-bit random request identifier. The server stores only hashes of the request identifier and pairing code.
- Pairing records the device identity only. It does not enable remote commands or upload contacts, messages, photos, location, microphone recordings or notification contents.

## Pairing
1. Install and open Abbie Companion.
2. Tap **Pair this phone** and keep the app open.
3. Copy the displayed code into the verified owner WhatsApp chat as `!pair-device CODE`.
4. Spi_tech confirms the pairing; the app displays the paired device ID.

Pairing requires the existing Spi_tech `DATABASE_URL` connection. The server creates two dedicated tables for pairing requests and registered Android devices; it does not modify the WhatsApp authentication records or existing bot store.

## Build a debug APK
With JDK 17 and Gradle 9.9.3 installed:
```sh
gradle assembleDebug
```
APK output: `app/build/outputs/apk/debug/app-debug.apk`.

## Legacy assistant features (removed in Abbie 1.1.6)
- Abbie no longer requests microphone permission, registers as Android assistant, or starts continuous listening.
- Phone finding remains available through the existing on-screen controls; voice commands have been removed.
- All app event announcements are nonverbal sound cues. No TTS engine, speech pack, or network speech synthesis is required.
- Notification text remains in the Android notification shade; Abbie adds an optional sound cue for the corresponding event.

## Next stages
1. Authenticated device heartbeat and revocation.
2. Narrow authenticated device-command API and server-side authorization.
3. Battery, connectivity and on-demand location capabilities.
4. Explicitly enabled contacts and notification access.
5. User-visible foreground service and reliable remote command delivery.
6. Accessibility automation only for user-approved, supported workflows.

## Security
- Never embed server secrets or long-lived shared credentials in the APK.
- Keep per-install private keys in Android Keystore.
- Pair only through a short-lived code confirmed by the verified owner WhatsApp chat.
- Authenticate and authorize every future command; add expiry, nonce/replay protection and audit records.
- Default to read-only capabilities.
- Require local confirmation for sending messages, deleting or sharing data, purchases and security-setting changes.
- Provide immediate pause, unpair and revoke controls.
- Never enable hidden recording or covert monitoring.

## Mobile Data Guard safety and limitations
- The firewall is local-only and does not inspect, store, or upload packet payloads. The VPN interface deliberately discards traffic from apps not on the allow-list.
- Apps selected in the allow-list are excluded from Abbie's VPN and use the normal Android network path. Abbie itself is always excluded so its controls remain reachable.
- The first implementation lists launchable apps. Some system components without launcher icons are not individually selectable.
- VPN permission is granted by Android's system confirmation. Only one VPN-based service can normally be active at a time.
- Unexpected packet-reader termination closes the VPN descriptor and stops the service instead of leaving an idle system-wide VPN route installed. Service restarts do not re-enable protection without a new explicit user action. If Abbie is force-stopped, uninstalled, or the VPN is revoked by Android, the VPN interface is removed and normal networking may resume. This is a user-controlled local firewall, not a tamper-proof device policy.
- No schedules are included in this first implementation; protection is explicitly started and stopped by the user.

## App data and battery usage
- Abbie provides shortcuts to Android's system mobile-data and battery-usage screens.
- Automated per-app alerts are not included: the Android usage-statistics permission required for cross-app attribution is flagged as a protected system permission by release lint. The project does not suppress that finding or request the permission.
- Per-app battery consumption is also not available through the ordinary public Android 10 SDK; use Android's own system attribution.
- Portrait eye detection and the speaking visualizer must still be visually checked on the Sharp A001SH; a successful build alone does not prove their on-device appearance.

## Android platform constraints
Android 10 scoped storage prevents unrestricted filesystem access. Abbie does not include a file browser or request broad storage access. Background location needs a separate permission and remains subject to OS limits. Camera access must be user-visible and obey Android background execution rules. Abbie does not request microphone access. Accessibility is not a general-purpose security bypass.

### Device notification reliability

Battery, power, network, flashlight, unlock, and Bluetooth reactions are registered with the notification-listener service lifecycle, not its transient notification-access binder connection. The listener disconnect callback therefore does not tear down device monitoring; resources are released when the service is destroyed. Hourly greetings select a varied option for each time-of-day period and avoid repeating the previous option across restarts.

### Live phone companion (0.8.7)

Abbie now runs a dedicated foreground service for phone awareness. It is started when the app opens and restored after device boot, independently of notification-listener access. The service reacts to battery/charging milestones, battery health and temperature, validated internet and Wi-Fi transitions, flashlight changes (when Camera permission is granted), screen unlock after a break, and Bluetooth state/device connections. Reactions use category-specific nonverbal sound cues, with cooldowns to prevent rapid repeats. A persistent low-importance Android service notification is shown while the companion is active; Android system policy, granted permissions, audio routing, and OEM battery management still apply.

The notification-listener service remains separate and is used only to detect app notifications and trigger nonverbal sound cues. Device-event monitoring is not tied to its binder connection.


## Spi_tech monitoring (Abbie 0.9.1)
- Open the Spi_tech section after securely pairing the phone to view authenticated operational records.
- Monitoring events include message received/processed/sent counts, processing failures, runtime errors, WhatsApp connection transitions and supported remote phone-command outcomes.
- Daily, weekly and monthly reports use Kampala calendar boundaries (daily from local midnight, weekly from Monday, monthly from the first day), include group/private aggregate counts, processing duration, error counts and Kampala-time trends. The API accepts custom report ranges up to 90 days. The Spi_tech backend version is 0.1.1.
- Recent event history shows event type, scope, outcome, component, duration and timestamp only. It never stores message bodies, raw WhatsApp JIDs, participant identities or chat names.
- Monitoring history is stored in PostgreSQL and automatically pruned after 90 days. If the database or network is unavailable, the app reports that monitoring is unavailable rather than inventing values.
- The version panel identifies installed Abbie Android version/versionCode, Spi_tech bot version, backend build commit, monitoring API version and schema version independently.
- Monitoring endpoints use the existing Android Keystore P-256 request signatures, timestamp validation and persistent nonce replay protection.

## Abbie 0.9.8 release validation and signing

The pull-request workflow runs unit tests, Android release lint, and builds both the debug APK and an unsigned release-variant APK when the protected signing credentials are unavailable. The unsigned APK is for validation only and cannot update an installed Abbie build. A distributable 0.9.8 release requires the repository Actions secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, and `KEY_ALIAS` (plus `KEY_PASSWORD` when it differs from the store password). The release workflow verifies that the resulting APK uses the existing Abbie signing certificate before publishing; it intentionally refuses to publish if the credentials are absent or the certificate does not match.
