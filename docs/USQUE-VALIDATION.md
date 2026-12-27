# Usque integration — 1.41 / code 42

Baseline: stable `v1.40`, main `9399283ed850df49acd1ce0637617957ae0caab7`. Owner requested an in-app Usque option delivered through the existing updater, and explicitly approved free WARP device registration and live tests on a disposable emulator. No physical box was installed, controlled or tested. No Amin TV changes.

## Implementation and privacy

- Only the official, unmodified `libusque_android.so` from Usque **v0.4.1**, source commit `229ba9f7a3028d03c20029c1b717eb1f65a942d0`, is integrated. Flutter, its UI, companion applications, chain configuration, proxies, Proton and VPNGate interfaces are not imported. The binary contains additional upstream engine components, but Amin Player exposes only the Consumer WARP tunnel.
- ABI archives are SHA-256 pinned in Gradle. Upstream supplies ARMv7, ARM64 and x86_64; the option is unavailable on 32-bit x86. Android 8/API 26 is the engine minimum; existing app features retain API 23 support. Release downloads are built explicitly with `-PaminTargetAbi=armeabi-v7a` to stay within the updater limit.
- A small JNI adapter retains the exact upstream symbol names. The native engine runs in a separate `:usque` process. Public status crosses Messenger IPC; native snapshots, assigned IPs, tokens and account keys do not. Upstream Android snapshot field names (`connectingH2`, `connectingH3`, `downloaded_bytes`) have a focused regression fixture.
- First use requires Cloudflare terms acceptance and Android VPN permission. The device identity is encrypted using a distinct Android Keystore alias and an atomic no-backup file. Existing profile storage and its encryption alias are untouched. Opening the settings screen does not register or connect.
- Only Amin Player's traffic is routed into the tunnel. Upstream sockets must pass Android socket protection and physical-network binding; generation changes include network/link-property changes. No exposed SOCKS/HTTP listener is enabled.
- Initial connection allows up to two minutes, followed by a bounded HTTPS catalogue probe explicitly bound to Android's VPN network. HTTP 200 must contain catalogue content and must not be a challenge/login placeholder. A service start alone never produces a successful result. Actual player progress separately marks the session playback-verified.
- Native health checks retain upstream transport recovery. Slow website checks do not periodically tear down an otherwise working video. Cancellation stops recovery; stale health work is scoped to its session. An unconfirmed native stop terminates only the separate engine process before another runtime can start.
- The option is off by default and outside `VpnPlan`. After explicit selection the home power button controls it; **استفاده از VPNهای قبلی** restores the existing profile sequence. Replacing an active VPN requires confirmation. Profiles, normal player behavior and updater logic are retained.
- Diagnostic exports are user initiated through Android's save-file picker. Only fixed result codes, whitelisted transport/state, elapsed time, numeric tunnel download totals and a playback flag are exported. Arbitrary native messages, addresses and credential-looking strings are rejected. No diagnostic upload is implemented.

## Licences and provenance

Usque is MIT; its copyright notice is bundled. Vendored OpenVPN 3 offers AGPL-3.0 **or MPL-2.0**; this distribution selects MPL-2.0 for the unmodified OpenVPN component. Full licence text and corresponding source links are included. BoringSSL, quiche, mbedTLS, Asio, LZ4 and Rust dependency notices are retained.

`tools/usque-notices.mjs` verifies crates.io archives against the pinned Cargo.lock and reads notice files without extracting archive paths. Missing archive notices are obtained from exact source commits recorded in the verified registry packages. The bundled manifest conservatively covers all 356 registry entries plus vendored notices, including unused host/build dependencies; Windows-only import-library entries are explicitly identified as not linked into Android. The audit has no unresolved notice entries. Licences are available from the Usque screen, in the APK assets and in this repository. No upstream engine source modifications or custom cryptography are introduced.

## Completed validation

- Debug and release builds; **30 JVM tests** in both variants; **43 JavaScript tests** and syntax check passed.
- Android lint debug/release: **0 errors, 37 warnings, 1 hint**. The baseline had 35 warnings; duplicated manifest warnings also describe the second, approved VPN service. Existing warnings were not suppressed or refactored.
- Disposable **Android 15/API 35 x86_64 emulator**, 1920×1080 with D-pad. This is a Google APIs phone image configured for landscape/D-pad, **not an ARM Xiaomi or an Android TV system image**. The upstream native engine does not provide 32-bit x86, so the existing x86 TV image cannot run this engine.
- Fresh-install safety: diagnostics reject credential/address strings and false-success HTML; opening settings leaves the VPN off, shows focusable controls and waits for terms acceptance. After registration, the full five-test VPN class passed (its fresh-only fixture is skipped once an identity exists). Existing-VPN confirmation/Cancel, cancelling during an attempt without revival, encrypted identity storage and unchanged legacy profile storage were verified.
- Live **HTTP/3** connection: FarsiLand catalogue loaded through Android's VPN network. Roshan S1E12 followed the original handoff to `farsiland.buzz`, played at least 15 seconds at 720p, duration 2,765 s. Native tunnel downloads increased by over 200 KB during the player test (about 15 MiB in that session); session playback verification was received through IPC. Remote Up/title, Pause/Play and Back passed. This provider exposed one quality, so the quality picker was unavailable.
- Live **HTTP/2 fallback**: UDP port 443 was temporarily rejected in both IPv4/IPv6 OUTPUT chains **inside the disposable emulator only**. Auto selected `h2`, the catalogue check passed, and the same real episode/control test passed with about 9 MiB received through the tunnel. Those exact firewall rules were removed in `finally`.
- Existing regressions: **16 device tests passed** — five Xray/privacy/storage fixtures, eight loading/page-transition fixtures, three title/history/remote fixtures. Xray loaded and validated a reserved-address VLESS fixture; no personal subscription or live Kerio server was used. Live FarsiPlex, next-season transitions and all quality/resume combinations were not revalidated.
- Android's first-use phone fullscreen onboarding intercepted an early remote check. After confirming that emulator-only system tip, the unchanged player control tests passed. A traffic assertion also caught use of the core snapshot counter instead of the Android snapshot counter; the adapter was corrected and the stricter live test passed.

## Size, memory and signed artifact

| Check | v1.40 | v1.41 |
| --- | ---: | ---: |
| ARMv7 signed APK | 18,173,341 bytes / 17.33 MiB | **26,074,770 bytes / 24.87 MiB** |
| Main process, warm home, x86_64 debug emulator snapshot | 106,628 KiB PSS | 105,084 KiB PSS |

The APK increases by 7,901,429 bytes (7.54 MiB), including the compressed native library and licence bundle. It remains 7,479,662 bytes below **33,554,432 bytes**. The two home snapshots show broadly comparable player-process memory, not a performance improvement; they exclude renderer/service processes and are not a benchmark. The optional separate service was observed at roughly **53–54 MiB PSS** during the live-test work and **32.4 MiB** after a cold launch with Usque selected but not connected. Usque is therefore an additional memory cost when used. It is not created by default for users who have never selected it. Xiaomi memory and speed remain to be measured.

- Package `com.enigma.farsilandtv`; versionName **1.41**, versionCode **42**; release is non-debuggable.
- Original signing certificate matches the downloaded v1.40 APK: SHA-256 `9b8b1f2743af69b8e0d4ed81e226987e25516a635e101ddff02aa90f53ed349c`.
- APK signature v1/v2/v3 and ZIP alignment verified. Only `armeabi-v7a` native libraries are packaged. Usque ELF is **ELF32 ARM**, hash `7e217ea2b34875a7f232aa664498163693c6c2bb67461e48bcc62abf4331df95`.
- ARMv7 ELF dynamic dependencies are Android system libraries: `liblog.so`, `libstdc++.so`, `libdl.so`, `libm.so`, `libc.so`. No missing `libc++_shared.so` or Flutter runtime is required. Android documents its small [system C++ ABI runtime](https://developer.android.com/ndk/guides/cpp-support#system) as `/system/lib/libstdc++.so`, distinct from GNU's STL.
- Signed APK SHA-256: `fd6e68bc3f261c42a36a05ae7cbb61875f270762906e95231f5128d7c2dfffc8`.

The ARMv7 binary was built/inspected, **not executed on physical ARM hardware**. No real Iranian connection was tested. The emulator's test-network success does not establish reliability in Iran. The aunt should update normally, explicitly select the experimental option and test a real episode. Existing working VPNs can continue to be used.

## Reproduce

With JDK 17 and Android SDK configured:

```powershell
node --check app/src/main/assets/tv-navigation.js
node --test tests/*.test.cjs
./gradlew.bat -PaminTargetAbi=x86_64 :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug
./gradlew.bat -PaminTargetAbi=armeabi-v7a :app:assembleRelease :app:testReleaseUnitTest :app:lintRelease
```

Run only on an explicitly selected disposable emulator. `UsqueDeviceTest` refuses physical hardware. Live registration requires the `liveUsque=true` argument and prior owner approval of terms/device registration, plus Android VPN consent; it is skipped in ordinary runs. `aminLivePlayback=true` adds actual provider playback in the same instrumentation lifetime, preventing a package restart from invalidating tunnel evidence. `expectedTransport=h2` validates the blocked-UDP fallback. The account is private test data and must never enter source or artifacts. Never apply emulator firewall rules to a physical device or host network.
