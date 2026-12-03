# Troubleshooting

## Thin gesture bar appears at the bottom in 24dp mode
This is expected behavior. In **Gestural inset (24dp, single bar)** mode, HyperOS SystemUI keeps its AOSP gestural overlay active so apps receive `24dp` bottom padding instead of clipping buttons at the screen edge. HyperFlow automatically suppresses its own bottom pill in this mode to prevent duplicate bars. If you want zero bottom bar, switch to **Hidden bar (0dp inset)**.

## 3-button bar comes back after switching launchers or rebooting
1. Make sure **Auto-reapply on reset** is enabled under **Navigation bar**.
2. Verify **WRITE_SECURE_SETTINGS** is granted or **Nightzuku / Shizuku** is authorized under **Settings → Permissions & status**.
3. Ensure **Autostart** is enabled and **Battery** is set to **No restrictions**.

## Accessibility service turns off after reboot
HyperOS aggressively kills background accessibility services when battery optimization or autostart restrictions are active. Enable **Autostart**, set **Battery → No restrictions**, and lock HyperFlow in Recents if needed. HyperFlow will also post a notification after boot if Accessibility is disabled.

## Extra gap below the keyboard
Enable **Keyboard gap fix** under **Settings → System setup** (requires Nightzuku or Shizuku). This disables `com.android.systemui.gesture.line.overlay` for user 0.

## Circle to Search opens regular Google Assistant / Gemini
1. Check that **Google** is set as the **Default digital assistant** (tap the shortcut in the Circle to Search card).
2. Update the Google app to the latest version.
3. On some China ROMs or unsupported device models, Google does not enable server-side Circle to Search flags without root; in that case the fallback opens regular Assistant.

## Restoring the 3-button bar
Tap **Restore buttons** in the **Navigation bar** card, or toggle HyperFlow off from the main switch or Quick Settings tile.
