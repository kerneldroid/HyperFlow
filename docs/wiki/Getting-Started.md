# Getting Started

## Requirements

- Xiaomi / POCO / Redmi device running HyperOS 3+ (Android 14–17; minimum SDK 29).
- A third-party launcher installed (e.g., Lawnchair, Nova Launcher, Niagara Launcher).
- No root required.

## Step 1: Allow Restricted Settings & Enable Accessibility

1. Install the official signed APK (`io.github.kerneldroid.hyperflow`).
2. Open HyperFlow → **Settings → Restricted settings** (or Android **App info → top-right menu → Allow restricted settings**).
3. Open **Accessibility settings** and enable **HyperFlow**.
   - HyperFlow only reads launcher icon coordinates on the active Home screen (for close-to-icon animations) and replays unused edge taps; it never reads passwords, messages, or non-launcher app content, and never requests internet access.

## Step 2: Keep HyperFlow Alive in HyperOS

1. Open **Settings → Battery** in HyperFlow and set Battery saver to **No restrictions**.
2. Open **Settings → Autostart** and enable background autostart so HyperFlow stays active after reboot.

## Step 3: Choose a Mode & Grant Navigation Permission (Edge Gestures Mode)

- If you use **Redirect mode**, no extra permissions are required. Keep the stock HyperOS / POCO launcher as the default Home app.
- If you use **Edge gestures mode** (recommended for using a third-party launcher as the true default Home app), grant one of the following:
  - **Nightzuku / Shizuku (recommended):** Start Nightzuku or Shizuku and tap the backend row under **Settings → Permissions & status** to authorize HyperFlow. This enables SystemUI overlay switching (`24dp` gestural inset mode) and the optional keyboard gap fix.
  - **One-time ADB command (no Nightzuku/Shizuku needed):**
    ```sh
    adb shell pm grant io.github.kerneldroid.hyperflow android.permission.WRITE_SECURE_SETTINGS
    ```
    This permission persists across reboots.
