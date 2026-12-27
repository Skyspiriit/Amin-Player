# Amin Player 1.41 — optional Usque VPN inside the app

**VPN آزمایشی (رایگان)** به خود Amin Player اضافه شد؛ نصب برنامهٔ جدا، تلفن یا فایل اشتراک لازم نیست. از **تنظیمات VPN → VPN آزمایشی (رایگان) → Usque → اتصال** شروع کنید. بار اول شرایط کلادفلر و اجازهٔ Android نمایش داده می‌شود. برای برگشت به فایل‌ها و روش‌های قبلی، **استفاده از VPNهای قبلی** را بزنید؛ تنظیمات قبلی حفظ می‌شوند.

این روش خاموش و اختیاری است. به‌روزرسانی برنامه VPN فعلی را تغییر نمی‌دهد. کارکرد آن در ایران باید روی اینترنت همان خانه آزمایش شود و تضمین‌شده نیست. [راهنمای فارسی](https://github.com/Skyspiriit/Amin-Player/blob/main/docs/USQUE-FA.md).

- Embedded, pinned Usque v0.4.1 native engine, without Flutter or a companion app. Consumer WARP, automatic HTTP/3/HTTP/2 selection, app-only tunnel, manual Connect/Disconnect and connection test.
- Explicit confirmation before replacing an active VPN. Encrypted private device identity, Persian diagnostics and user-initiated sanitized report export. No diagnostic upload.
- Existing profiles, Xray/VLESS, Kerio, import, normal playback, history, favourites, responsive loading and updater implementation are preserved. Usque is separate from the existing automatic profile sequence.
- Live x86_64 emulator checks passed for catalogue access and real FarsiLand → farsiland.buzz episode playback, native tunnel traffic, D-pad/title and Pause/Play. UDP-blocked testing also passed using HTTP/2 fallback. 30 JVM tests, 43 JavaScript tests, existing 16 device regressions and the new VPN safety/live tests passed. Lint has no errors.

Version **1.41 / code 42**. Download **Amin-player-42.apk**, the signed **ARMv7** update, **24.87 MiB** (26,074,770 bytes; below the updater's 32 MiB cap). Original package **com.enigma.farsilandtv** and signing identity verified against v1.40. Install as an update; do not uninstall or clear app data.

No physical Xiaomi installation or Iranian-network test was performed. Runtime tests used an Android 15 x86_64 landscape/D-pad emulator; the ARMv7 release was built and inspected. The VPN service adds roughly 54 MiB PSS in the emulator when used; performance on the older Xiaomi still needs testing. Live FarsiPlex and every quality/resume/season path were not revalidated. See [validation and licence provenance](https://github.com/Skyspiriit/Amin-Player/blob/main/docs/USQUE-VALIDATION.md).
