# Sofadrop Companion

> **Work in progress** — Companion utility for Android TV, Google TV, and Fire TV designed alongside [Sofadrop](https://github.com/rfmarcos/sofadrop).

Open-source TV helper to switch your system screensaver **without a PC or typing ADB commands**, and to map remote buttons to Sofadrop wallpaper actions.

## Planned features

* **No-PC screensaver switcher (Google TV & Fire OS 7):**
  * Works with **any installed `DreamService` screensaver** (with **Sofadrop** and the TV's original screensaver highlighted for one-click switching/restoring, plus support for others like Aerial Views, Fotoo, etc.).
  * **Fire OS 7 / 8:** one-time on-TV setup via local self-ADB (short-lived local VPN loop, same MIT approach popularized by Stickman / Home Redirect).
  * **Google TV (Android 12 / 14+):** one-time pairing via local web UI + QR code from a phone browser (auto-discovering Wireless Debugging ports via mDNS — no companion phone app required).
  * Configurable screensaver idle timeout and one-click undo/restore.
* **Fire OS 8.1+ screensaver support:**
  * Fire OS 8.1+ ignores `screensaver_components` and enforces Amazon's Ambient Experience. Sofadrop Companion detects when Ambient Experience starts and launches Sofadrop's `SofascreenActivity` cleanly on top (validated on Fire OS 8.1.8.6).
* **Remote button shortcuts for Sofadrop:**
  * Uses `AccessibilityService` key filtering (no low-level `EVIOCGRAB` input capture, so it coexists cleanly with **Home Redirect** and similar remappers).
  * Supports **Open current wallpaper's title** (`com.rfmarcos.sofadrop.ACTION_OPEN_CURRENT_WALLPAPER`) and **Start Sofadrop screensaver** (`SofascreenActivity`), scoped to the launcher by default so in-app playback keys aren't disrupted.

## License

MIT. See [LICENSE](LICENSE).
