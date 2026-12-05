<h1><img src="docs/assets/hyperflow-icon.svg" width="48" height="48" align="absmiddle" alt=""> HyperFlow</h1>

HyperFlow is a zero-root Android utility for Xiaomi HyperOS 3+ that lets you use third-party launchers (such as Lawnchair, Nova, or Niagara) while keeping full-screen gesture navigation. Its interface is built with [MIUIX](https://github.com/compose-miuix-ui/miuix) and Material You dynamic colors.

[Download](https://github.com/kerneldroid/HyperFlow/releases) · [Wiki](https://github.com/kerneldroid/HyperFlow/wiki) · [Verify a release](https://github.com/kerneldroid/HyperFlow/wiki/Verify-a-Release) · [Security](SECURITY.md)

## Why HyperFlow exists

On HyperOS 3+, setting a third-party app as the default Home launcher forces SystemUI back to the 3-button navigation bar and disables system full-screen gestures, leaving a dark scrim and missing gestures in third-party launchers. HyperFlow provides two zero-root workarounds without modifying system partitions or requiring root.

## Modes

- **Edge gestures (custom default):** Keep your third-party launcher set as the default Home app. HyperFlow hides the 3-button bar (via `WRITE_SECURE_SETTINGS`, [Nightzuku](https://github.com/kerneldroid/Nightzuku), or Shizuku) and provides low-latency edge Back, Recents (bottom pause or side-edge hold), horizontal app switching, and Circle to Search gesture bindings.
  - **Gestural inset (24dp, single bar):** Keeps AOSP gestural bottom padding in apps without 3 buttons and without a dark bottom bar scrim.
  - **Hidden bar (0dp inset):** Removes the system navigation bar completely via `force_fsg_nav_bar=1` and renders HyperFlow's own animated bottom indicator.
- **Redirect (keep system gestures):** Keep the stock HyperOS / POCO launcher as the default Home app so native system gestures remain intact, while HyperFlow redirects Home events to your chosen launcher with Recents and dialog guards.

## Features

- **Zero root required:** Works with Accessibility Service alone (Redirect mode) or with one-time ADB `WRITE_SECURE_SETTINGS` / Nightzuku / Shizuku (Edge Gestures mode).
- **AOD & Lockscreen aware:** Automatically detaches gesture overlays on screen-off, AOD, and lockscreen, with a smooth entrance animation on unlock.
- **Circle to Search:** Invokes Android's `IVoiceInteractionManagerService` session directly (with live detection of Google App, `CONTEXTUAL_SEARCH` feature, Default Digital Assistant, and MiCTS helper).
- **Quick Settings tile & watchdog:** Toggle HyperFlow from Quick Settings and auto-reapply navigation settings if HyperOS resets them.
- **Localized UI:** English, Russian, and Simplified Chinese with an in-app language selector.

## Get started

1. Download the signed release APK from [Releases](https://github.com/kerneldroid/HyperFlow/releases). Package ID: `io.github.kerneldroid.hyperflow`.
2. In HyperOS **App info → top-right menu**, enable **Allow restricted settings**, then enable **HyperFlow** in **Accessibility settings**.
3. Disable battery restrictions and enable **Autostart** so HyperOS keeps the service alive.
4. For **Edge gestures** mode, authorize **Nightzuku** / **Shizuku** or grant once via ADB:

```sh
adb shell pm grant io.github.kerneldroid.hyperflow android.permission.WRITE_SECURE_SETTINGS
```

See the [Getting Started Wiki](https://github.com/kerneldroid/HyperFlow/wiki/Getting-Started) for full setup and troubleshooting steps.

## Build from source

Requires JDK 21 and Android SDK 37 (minor API level 2) with Build Tools `37.0.0`.

```sh
git clone https://github.com/kerneldroid/HyperFlow.git
cd HyperFlow
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

Release builds in GitHub Actions are signed from repository secrets and published with Sigstore build provenance attestations (`hyperflow-provenance.sigstore.json`) and `SHA256SUMS.txt`.

## Acknowledgments

Clean-room Apache-2.0 implementation. Thanks to [HyperGesture](https://github.com/h3nc4/HyperGesture) and its contributors for community research on HyperOS navigation behavior and UX ideas (touch passthrough, Quick Settings banking-mode toggle, and screen-pinning handling). No GPL code is used or adapted.

## License

Licensed under the [Apache License 2.0](LICENSE).
