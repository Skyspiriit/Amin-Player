# Amin Player 1.39

Version 1.39 / versionCode 40 — signed ARMv7 APK.

## Changes

- Revealing playback controls shows the selected movie or series title for five seconds, with large white/gold text and bundled Vazirmatn. Available season/episode details appear without taking remote focus.
- Selected-title metadata survives the existing playback handoff and history. Missing or conflicting episode details are omitted rather than inherited from a previous episode.
- The recommendations heading is **پیشنهاد برای تماشا**. Continue Watching, recommendation rotation, playback controls, saved settings, startup intro and existing VPN functionality are preserved.

The proposed 48-hour and weekly recommendation groups remain **hidden**: the content source does not provide reliable playable-link addition timestamps. They are not advertised as available in this version.

## Validation and compatibility

- JavaScript syntax and 40 Node tests pass; 30 Android JVM tests pass in each debug/release variant. Builds pass and lint has zero errors (35 warnings per variant).
- Preparation testing on an Android TV 14 emulator passed three deterministic title/history/remote tests and one live Roshan S1E12 test, including video advancement and media Pause/Play. Live FarsiPlex, seeking, quality switching, next-season and full resume behavior were not all retested. See [validation](VALIDATION-1.39.md).
- No 1.39 playback test or installation was performed on the physical Xiaomi box.
- Package `com.enigma.farsilandtv` and the original signing certificate are preserved. Install as an update to retain application data. No signing key is included.
- `Amin-player-40.apk`: 18,169,245 bytes (17.33 MiB), within the existing updater's 32 MiB limit. APK signatures v1/v2/v3 and alignment verify.
- APK SHA-256: `4b0855913c0280732b5454f8163a557b2c6edd848486fd363f8325acbff1841f`.

Download **Amin-player-40.apk** to install; the source ZIP is for development. Publishing this release does not install it on any TV.
