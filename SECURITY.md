# Security Policy

## Project status

HyperFlow is an independent, fan-made community project for Xiaomi HyperOS devices. It is not affiliated with Xiaomi, Google, or any launcher developer. Reports are handled on a best-effort volunteer basis with no SLA and no bug bounty program.

## Supported versions

Security reports are accepted for:
- The latest official CI-built release (`io.github.kerneldroid.hyperflow`)
- The `main` branch

Older releases, unofficial forks, and third-party repacks are not supported.

## Scope

### In scope
- Privilege escalation or unintended command execution in `NavShellUserService` (`INavShellService`)
- Spoofing or unauthorized triggering of Accessibility or navigation-bar control paths
- Unintended data exposure or permission bypasses in `HyperFlow`

### Out of scope
- Capabilities intentionally delegated to `Nightzuku` / `Shizuku` (`uid 2000`) or `WRITE_SECURE_SETTINGS` by the device owner
- Issues requiring existing ADB shell access, root access, or physical access to an unlocked device
- HyperOS SystemUI bugs or launcher bugs outside HyperFlow

## Reporting a vulnerability

1. **GitHub Security Advisories (preferred):** Submit privately via [Report a vulnerability](https://github.com/kerneldroid/HyperFlow/security/advisories/new).
2. **Email:** Send details to [kerneldroid@proton.me](mailto:kerneldroid@proton.me) without secrets or private tokens.

Include the HyperFlow version, HyperOS / Android version, reproduction steps, and expected vs. actual behavior.
