# Amin Player — continuation checkpoint

Prepared **1.41 / code 42**, branch `feature/usque-vpn-20261227`, from stable v1.40/main `9399283ed850df49acd1ce0637617957ae0caab7`: optional in-app Usque/WARP requested by the owner for device-updater delivery. Live WARP registration/testing was expressly approved. See [Usque validation, size, memory, signing and licence provenance](USQUE-VALIDATION.md), [Persian instructions](USQUE-FA.md) and [release notes](../RELEASE-1.41.md). The feature is off by default and outside the previous profile sequence. Existing package, signing identity, updater, profiles and playback are preserved. Physical device installation is **not** authorized in this task and none was performed. Iran and real ARM/Xiaomi runtime checks remain with the family tester.

## Previous navigation responsiveness checkpoint

6 December 2026. Stable baseline: **v1.39 / code 40**, `main` commit `40f4502cf0d687dd9557ed0415759994629b014b`.
Release preparation: **1.40 / code 41**, branch `fix/immediate-page-transitions-20261206`. The owner subsequently authorized publishing this fix as a stable release for the device updater. Package, signing identity, updater, VPN, saved data, playback quality policy, startup artwork/audio and dependencies are unchanged. Physical installation remains with the owner.

## Fix

- The existing loader is shown synchronously at native navigation and allowed main-frame link navigation. Its former 350 ms delay and 220 ms fades are removed; the first loader frame is opaque, with the same artwork, palette and existing progress motion.
- The attached WebView stays `INVISIBLE` until the current document has committed, the TV script has prepared its DOM, and Android's visual-state callback confirms that DOM is ready to draw. No blank-page navigation, cache clearing, history clearing or replacement WebView is used.
- Preparation callbacks check navigation generation, current URL, active URL and error state. Late starts cannot replace an already shown error; obsolete history/commit/finish callbacks cannot reveal another page.
- DOM readiness uses a small 100 ms probe instead of repeatedly evaluating the entire TV script with the former 400 ms retry delay. There is no minimum loader dwell time. Redirects retain the existing two-minute loading budget.
- Provider POSTs can wait for a response before WebView sends `onPageStarted`. The existing, trusted player-click path therefore sends a loading hint through the origin-scoped message channel first. It checkpoints playback progress and leaves the site's original click, form, method, selected fields, cookies and session untouched. Both JavaScript and native code validate the exact HTTPS player hosts. A pending season lookup gets the click first; other-window form targets and unrelated/cancelled clicks are excluded.
- Same-document fragments do not cover the page. Back, error/Retry and the existing design remain in place. Foreground resume and skipping the startup intro restore the correct loading screen when a navigation remains pending.

[Android's visual-state documentation](https://developer.android.com/reference/android/webkit/WebView#postVisualStateCallback(long,%20android.webkit.WebView.VisualStateCallback)) describes DOM readiness for drawing; it is not proof that a video frame has decoded. [The WebViewClient documentation](https://developer.android.com/reference/android/webkit/WebViewClient#onPageFinished(android.webkit.WebView,%20java.lang.String)) explains why `onPageFinished` alone is insufficient.

## Validation

- The new immediate-cover regression **failed on the previous v1.39 x86 test build**: the loader was still `GONE` immediately after navigation. It passes with this change.
- **43 JavaScript tests**, syntax check, **30 JVM unit tests**, debug builds and Android lint passed. Lint has zero errors, 35 warnings and one hint; no new dependency or lint suppression was introduced.
- Disposable Android TV 14 x86 emulator, 1920×1080: **8 transition tests passed**. They exercise synchronous cover/opaque first frame, real link requests before a gated response, stale callbacks, rapid A/B/C navigation with per-frame visibility checks, same-document fragments, remote Back during a pending load, HTTP 503/Retry, and an original provider-style POST to the FarsiPlex origin plus player controls.
- Existing title/history/remote instrumentation: **3 passed**. The separate live playback test: **1 passed**. Roshan S1E12 followed the actual FarsiLand-to-`farsiland.buzz` handoff, played 720p for at least 15 seconds (duration 2,765 s), showed the correct selected title and supported remote Pause/Play. That stream offered one quality, so its quality dialog was not exercised. Live FarsiPlex, next-season transitions, every quality/resume path and real Iranian network conditions were not revalidated.
- The native cover operation measured **23 ms in the final warm emulator fixture**. This measures the synchronous UI state change, not network speed, display scanout or a timing promise for the Xiaomi hardware.
- ARMv7 debug test build passed; the APK reports only `armeabi-v7a`. It is 20,703,900 bytes (debug packaging). The authorized 1.40 release is built separately using release packaging and the original signer, with package/version/certificate/ABI/size checked before publication.
- **No physical device was installed, controlled or tested** in this task. The Xiaomi needs separately authorized acceptance testing. Do not clear any device's data or profiles.

## Reproduce

With JDK 17 and the project's Android SDK configured:

```powershell
node --check app/src/main/assets/tv-navigation.js
node --test tests/*.test.cjs
./gradlew.bat -PaminTargetAbi=x86 :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug
./gradlew.bat -PaminTargetAbi=armeabi-v7a :app:assembleDebug
```

Run `PageTransitionDeviceTest` and `TitleOverlayDeviceTest` only on an explicitly selected disposable emulator. The former refuses physical hardware, serves local response fixtures through the production WebView client, restores its intro switches and exports only fixture timing/screenshot evidence. `TitleOverlayLiveDeviceTest` requires the explicit `aminLivePlayback=true` instrumentation argument and internet access. Never run VPN/import fixtures against a family's saved profiles.

The owner authorized merging and publishing this fix as 1.40/code 41. Preserve the original package and signer; attach `Amin-player-41.apk` to stable tag `v1.40`, with source ZIP and checksums. The existing updater reads the latest stable release and verifies its asset digest. Do not install on or clear data from a physical box as part of this publication task.
