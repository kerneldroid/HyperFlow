# Bypass Modes

HyperOS 3+ locks system full-screen gesture navigation to the stock launcher (`com.miui.home`, `com.mi.android.globallauncher`, `com.xiaomi.mihomelauncher`). Setting any third-party launcher as default causes SystemUI to revert to the 3-button navigation bar. HyperFlow addresses this with two modes.

## 1. Edge Gestures (Custom Default Launcher)

Your third-party launcher is set as the true default Home app. HyperFlow hides the 3-button bar and provides its own non-focusable `TYPE_ACCESSIBILITY_OVERLAY` edge and bottom gesture zones.

### Navigation Bar Strategies

| Strategy | System Keys & Overlays | Bottom Padding (Insets) | Visual Bar |
| :--- | :--- | :--- | :--- |
| **Gestural inset (24dp, single bar)** | `force_fsg_nav_bar=0`, `navigation_mode=2`, enables `com.android.internal.systemui.navbar.gestural`, disables `threebutton` & HyperOS bar overlays | `24dp` preserved in all apps (prevents clipped bottom nav bars) | Thin system handle drawn by SystemUI; HyperFlow suppresses its own pill to avoid double bars |
| **Hidden bar (0dp inset)** | `force_fsg_nav_bar=1`, `navigation_mode=2`, optional `hide_gesture_line=1` | `0dp` (full edge-to-edge) | Optional animated bottom pill rendered by HyperFlow |

> **Note:** In `Gestural inset (24dp)` mode, the thin gesture handle at the bottom is rendered by HyperOS SystemUI itself so apps receive proper bottom window insets. This is expected system behavior, not a bug. Switch to `Hidden bar (0dp inset)` if you want the system bar removed completely.

## 2. Redirect Mode (Keep System Gestures)

The stock HyperOS / POCO launcher remains the default Home app so native HyperOS animations and system gestures remain untouched. When `TYPE_WINDOW_STATE_CHANGED` detects a return to the stock launcher home screen, HyperFlow launches your chosen third-party launcher.

- **Recents guard:** Inspects localized accessibility labels (English, Russian, Simplified Chinese) and system dialog class names so Recents and system popups are not interrupted.
- **Open on unlock:** Optionally opens your target launcher immediately after unlocking the screen.
