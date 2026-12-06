# Amin Player 1.40 — faster page transitions

**جابه‌جایی روان‌تر بین صفحه‌ها:** با انتخاب صفحه یا پخش، صفحهٔ بارگذاری بلافاصله نمایش داده می‌شود. صفحهٔ قبلی تا آماده‌شدن صفحهٔ تازه پنهان می‌ماند تا تصویرهای نامربوط چشمک نزنند. ظاهر برنامه، ادامهٔ تماشا و دکمهٔ بازگشت حفظ شده‌اند.

- The existing loading screen appears immediately, with no 350 ms wait or transition fades. No new animation or dependency.
- Old WebView content stays hidden until the current page and its TV styling are ready to draw. Late callbacks cannot reveal another page or cover the error screen again.
- Original provider forms, POST selections and cookies remain intact. Playback clicks signal the loading cover early, and progress is checkpointed before leaving.
- Same-page links, remote Back, history, error/Retry, playback controls, VPN, startup animation/audio and updater behavior are preserved.

Version **1.40 / code 41**. ARMv7 asset **Amin-player-41.apk**. Original package **com.enigma.farsilandtv** and signing identity preserved. Install as an update; do not uninstall or clear app data.

Validation: 43 JavaScript tests, 30 JVM tests, Android lint (zero errors), x86/ARMv7 builds, eight transition tests, three existing title/history/remote tests and one actual episode playback test passed on the Android TV 14 emulator. The prior v1.39 build fails the new immediate-loading regression; this fix passes. Real playback used Roshan S1E12 through farsiland.buzz, including 15 seconds of video advancement and remote Pause/Play. The live stream offered one quality; the quality picker and every resume/next-season combination were not revalidated. FarsiPlex POST handoff was exercised with a local response fixture.

The final release variant, package/version, original certificate, ARMv7 ABI, ZIP alignment, size below 32 MiB and uploaded digest are verified before the stable release becomes visible. Physical Xiaomi acceptance and device-driven installation remain for the owner. See [the validation checkpoint](docs/CLOUD_HANDOVER.md).
