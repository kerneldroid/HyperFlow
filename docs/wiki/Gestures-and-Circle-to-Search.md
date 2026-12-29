# Gestures & Circle to Search

## Supported Edge Gestures

- **Side Edge Back:** Swipe inward from the left or right edge. Supports both distance threshold and fast velocity flicks, plus slide-back cancellation.
- **Side Edge Hold for Recents:** Swipe inward past the threshold and hold briefly (`240 ms`) to morph the indicator into Recents.
- **Bottom Edge Home:** Swipe up from the bottom edge.
- **Bottom Edge Recents:** Swipe up past the threshold and pause briefly (`75–125 ms`), or perform a deliberate slow high pull.
- **Horizontal Quick Switch:** Swipe left or right along the bottom edge to switch to the previous app.
- **Landscape Guard:** Requires a second upward swipe within 2 seconds in landscape orientation to prevent accidental exits in games or full-screen video.
- **AOD & Lockscreen Suppression:** Overlays detach automatically on `ACTION_SCREEN_OFF` and re-attach with a smooth entrance animation after unlock.

## Reserve the bottom center

Enable **Reserve bottom center** in Edge Gestures to leave the middle 40% of the bottom edge free of HyperFlow touch windows. Home, Recents and quick switch remain available from the two outer strips; corner gestures retain their existing setting. The native gesture line is requested visible, and HyperFlow's custom pill and bottom-center hold are suspended. To use Xiaomi-specific assistant gestures, select HyperOS FSG and disable the keyboard gap fix. Native gesture availability depends on the ROM and system navigation configuration. Disable the option to restore the previous layout.

## Circle to Search

HyperFlow supports triggering Pixel-style Circle to Search via three configurable gestures:
- **Bottom center hold (Pixel style)**
- **Bottom corner diagonal swipe**
- **Side edge swipe & hold**

### How Invocation Works (Zero Root)

1. **Primary (`IVoiceInteractionManagerService`):** Calls `showSessionFromSession(null, bundle, 7, attributionTag)` with `omni.entry_point = 1` and `invocation_time_ms`. Requires the Google app (`com.google.android.googlequicksearchbox`) to be installed and selected as the **Default digital assistant** (no root or Shizuku required).
2. **Helper fallback:** Launches MiCTS (`com.parallelc.micts`) if installed.
3. **Privileged fallback:** Calls `service call contextual_search 1 i32 2` when authorized and permitted by the ROM.
4. **Standard fallback:** Launches `Intent.ACTION_ASSIST` with Omni extras.

### Live Diagnostics

The **Circle to Search** card checks:
- Whether `com.google.android.googlequicksearchbox` is installed.
- Whether the ROM declares `com.google.android.feature.CONTEXTUAL_SEARCH`.
- Whether Google is currently set as the Default Digital Assistant (`Settings.Secure.assistant` / `voice_interaction_service`).
- Use **Test Circle to Search** to verify which trigger path executes on your device. If Google Assistant or Gemini opens instead of Circle to Search, Google's server-side flag for Circle to Search is not enabled for your device/account.
