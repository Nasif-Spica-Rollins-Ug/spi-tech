# Abbie 1.1.1

- Android version name: `1.1.1`
- Android version code: `28`
- Application ID: `com.spitech.abbie`
- Includes the merged dual-mode voice selection work: prefer an installed on-device voice for reliable offline speech, with a network voice fallback only when no on-device voice is available.
- Keeps voice selection consistent between the main speech path and the shared speech coordinator.
- Target device compatibility remains Android 10 (Sharp A001SH); actual installed voice quality and availability depend on the device's TTS engine and language packs.

The release build must pass the repository's Android tests, lint, APK packaging, version verification, and signing-certificate continuity checks before distribution.
