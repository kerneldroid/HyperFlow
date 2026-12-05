# HyperFlow — Agent & Contributor Guidelines

## 1. Project Overview
- **Application ID**: `io.github.kerneldroid.hyperflow`
- **Mission**: Zero-root third-party launcher activation and full-screen gesture navigation helper for Xiaomi HyperOS 3+ (Android 14–17).
- **UI Stack**: Jetpack Compose + MIUIX (`top.yukonga.miuix.kmp:miuix-ui`, `miuix-preference`) with Monet Dynamic Colors (`ColorSchemeMode.MonetSystem`).
- **License**: Apache-2.0.

## 2. Clean-Room & Licensing Policy
- **Zero Copyleft Contamination**: Never read, reference, adapt, or copy code from `GPL`, `AGPL`, or `LGPL` repositories.
- Only use Apache-2.0, MIT, BSD, or official Android / AOSP documentation and APIs.
- All dependencies added to `app/build.gradle.kts` must be permissively licensed and vetted for minimal APK footprint.

## 3. Versioning Policy (Strict SemVer)
HyperFlow follows **Semantic Versioning (`MAJOR.MINOR.PATCH`)** in `app/build.gradle.kts` (`versionName`) paired with a strictly monotonic `versionCode`:

- **PATCH (`x.y.Z`, e.g., `1.8.1`, `1.8.2`)**:
  - Bug fixes, crash/lifecycle fixes, gesture responsiveness or animation polish, inset/overlay adjustments, ProGuard tightening, translation fixes, and unit test additions.
  - **Never increment MINOR for small fixes or polish.**
- **MINOR (`x.Y.0`, e.g., `1.8.0`, `1.9.0`)**:
  - New user-facing features, new screens, new gesture bindings, new bypass modes, or new app localizations. Resets `PATCH` to `0`.
- **MAJOR (`X.0.0`, e.g., `2.0.0`)**:
  - Major architectural or UI overhauls, or breaking preference/config migrations. Resets `MINOR` and `PATCH` to `0`.
- **`versionCode`**:
  - Always increment by `+1` on every release build. Never reuse or decrease `versionCode`.

## 4. Code Commenting & Documentation Standards
- **Language**: All code comments, KDoc blocks, commit messages, test names, and repository docs (`AGENTS.md`, `README.md`) must be written in **clear, professional English**. Never leave Russian, Chinese, or other non-English comments in source files (localized user strings belong exclusively in `res/values-*/strings.xml`).
- **Explain "Why", Not "What"**: Write comments only when explaining non-obvious invariants, Android/HyperOS framework quirks, Binder transaction flags, or concurrency contracts. Do not narrate trivial lines of code.
- **No Informal or AI Narration**: Never include casual remarks, TODO fluff, changelog commentary, or conversational notes (e.g., "fixed bug here", "hacky workaround", "let's do X").
- **Keep Comments Accurate**: Whenever you modify a constant, threshold, formula, or API level target, update any adjacent comment in the same edit so comments never drift from implementation.
- **KDoc**: Document public/internal helper objects (`CircleToSearchLauncher`, `NavBarGuard`, `StockHomeFilter`, `GestureVisualOverlayView`) with concise KDoc stating purpose, preconditions, and fallback behavior.

## 5. Architecture & Android 14–17 Lifecycle Rules
- **No Root**: Root/Magisk/LSPosed must never be required. Optional privileged shell operations use `Nightzuku` or `Shizuku` through `INavShellService` (`NavShellUserService`), displaying only the single detected backend name (`Nightzuku` or `Shizuku`, never combined slashes).
- **Minimal Permissions**: Never request `QUERY_ALL_PACKAGES`; declare explicit `<queries>` entries in `AndroidManifest.xml`. `canRetrieveWindowContent="true"` is strictly scoped to indexing launcher icon bounds (never reading passwords or non-launcher app content), and `canPerformGestures="true"` is strictly scoped to edge touch passthrough (`dispatchGesture`).
- **Safe Receivers & Direct Boot**: Register dynamic system `BroadcastReceiver`s with `ContextCompat.RECEIVER_NOT_EXPORTED`. Never access credential-encrypted (`CE`) DataStore before user unlock (`BOOT_COMPLETED` only, no `directBootAware` CE reads).
- **Concurrency & Timeouts**:
  - Serialize Binder `UserService` binding with a `Mutex` and clean up deferreds on timeout.
  - Drain process streams and enforce bounded timeouts (`waitFor(timeout, TimeUnit)`) in `NavShellUserService`.
  - Run `NavBarGuard` mutations that must outlive `TileService` or `BroadcastReceiver` lifecycles on `HyperFlowApp.appScope`.
  - Avoid synchronous Binder/PackageManager IPC on the Main thread during `ViewModel` initialization.
- **Overlay & Window Hygiene**:
  - Set `layoutInDisplayCutoutMode` (`ALWAYS` on API 30+, `SHORT_EDGES` on API 29) and read screen bounds from `WindowManager.currentWindowMetrics` on API 30+.
  - Diff overlay-relevant config fields before detaching/re-attaching `WindowManager` views so unrelated preference changes do not disrupt active gestures.
  - Cancel all `Handler` callbacks and `ValueAnimator`s in `detachAll()`.
  - Never render HyperFlow's custom bottom pill when `NavHideStrategy.AOSP_GESTURAL_INSET` is active (SystemUI already draws its thin gestural handle).

## 6. UI, MIUIX & Localization Rules
- **100% Resource-Backed Strings**: Every user-visible string (including toasts and clipboard labels) must live in `values/strings.xml`, `values-ru/strings.xml`, and `values-zh-rCN/strings.xml` with strict key and format-specifier parity.
- **Zero Marketing Copy**: Keep all UI labels and summaries concise, factual, and utility-focused.
- **Zero Decorative Unicode**: Use Material Symbols Rounded `ImageVector`s in `HyperFlowIcons.kt`; never put emoji or decorative Unicode glyphs in Kotlin UI files or string resources.
- **MIUIX Navigation & Motion**:
  - Preserve `CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides this)` in `MainActivity`.
  - Collect `StateFlow`s in Compose with `collectAsStateWithLifecycle()`.
  - Use `HorizontalPager` for bottom tabs and `AnimatedContent` with HyperOS deceleration easing (`CubicBezierEasing(0.22f, 1f, 0.36f, 1f)`) for screen transitions.

## 7. Build, Test & Release Verification Checklist
Before publishing or tagging any release:
1. Verify 100% string-key parity across `values`, `values-ru`, and `values-zh-rCN`.
2. Run unit tests and release build:
   ```bash
   ./gradlew :app:testDebugUnitTest :app:assembleRelease
   ```
3. Confirm **zero Kotlin compiler warnings** and all unit tests passing.
4. Verify signed release APK with `apksigner verify --verbose` (v2+ scheme) and `aapt2 dump badging` (`versionCode`, `versionName`, `locales`).
5. Package the release APK with `SHA256SUMS.txt` and ensure no signing keystores or `local.properties` are committed to source control.
