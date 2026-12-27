<h1 align="center">Sofadrop Companion</h1>

<p align="center"><b>Set up your TV screensaver and Sofadrop remote shortcuts without a PC.</b></p>

<p align="center">
  <a href="https://github.com/rfmarcos/sofadrop-companion/releases/latest"><img src="https://img.shields.io/github/v/release/rfmarcos/sofadrop-companion?label=release&amp;logo=github&amp;color=FB8B2F&amp;style=for-the-badge&amp;labelColor=0F0F1F&amp;logoColor=white" alt="Latest release"></a>
  <a href="https://github.com/rfmarcos/sofadrop-companion/releases"><img src="https://img.shields.io/github/downloads/rfmarcos/sofadrop-companion/total?label=downloads&amp;logo=github&amp;color=F76B3B&amp;style=for-the-badge&amp;labelColor=0F0F1F&amp;logoColor=white" alt="Downloads"></a>
  <a href="#installation"><img src="https://img.shields.io/badge/Downloader-5452369-F44C46?logo=android&amp;style=for-the-badge&amp;labelColor=0F0F1F&amp;logoColor=white" alt="Downloader code 5452369"></a>
  <a href="https://ko-fi.com/rfmarcos"><img src="https://img.shields.io/badge/support-Ko--fi-C62660?logo=kofi&amp;style=for-the-badge&amp;labelColor=0F0F1F&amp;logoColor=white" alt="Support on Ko-fi"></a>
</p>

Sofadrop Companion is a free, open-source (MIT) helper app for Android TV, Google TV and Fire TV. It switches your TV's screensaver **without a computer or typing ADB commands**, and it can map remote buttons to [Sofadrop](https://github.com/rfmarcos/sofadrop) actions.

It is designed to work alongside **[Sofadrop](https://github.com/rfmarcos/sofadrop)**, but it lists and switches **any installed `DreamService` screensaver** (Sofadrop, Aerial Views, Fotoo, your TV's original backdrop, etc.).

## Compatibility

| Platform | Detection / setup | Screensaver behavior |
|---|---|---|
| **Android TV** (classic, Android 7.1+) | Opens the system screensaver picker (`ACTION_DREAM_SETTINGS`) so you can choose Sofadrop or another screensaver directly. On **Android TV < 11 (API < 30)** it also offers on-TV self-ADB setup; **Android TV 11+** offers phone QR pairing when Secure settings are needed. Manual ADB commands are always available as fallback. | Standard `DreamService` picker, idle delay and optional remote shortcuts. |
| **Google TV** (Android 12 / 14+) | Pair from your phone: scan a QR code on the TV to open a local setup page in your phone browser, then enter the 6-digit Wireless Debugging pairing code. The TV finds the Wireless Debugging ports on its own via mDNS. Manual ADB commands are the fallback. | Lists every installed `DreamService` (Sofadrop and the original TV screensaver highlighted), idle delay, auto-restore after updates and optional remote shortcuts. |
| **Fire OS 6 / 7** | On-TV setup with no PC: Companion runs a short-lived local loopback VPN to talk to the TV's own `adbd`, grants its permissions and enables Accessibility. Accept the VPN request and "Allow USB debugging?" on the TV. | Writes the system `DreamService` screensaver (`screensaver_components` and default), idle delay (including `contextual_screen_off_timeout`), auto-restore after updates and optional remote shortcuts. |
| **Fire OS 8+** | Same on-TV self-ADB setup as Fire OS 6 / 7. | Fire OS 8 ignores `screensaver_components` and always starts Amazon's Ambient Experience, so Companion offers **Replace Ambient Experience with Sofadrop**: it detects when Ambient Experience starts and opens Sofadrop's `SofascreenActivity` cleanly on top. Needs Sofadrop installed, Overlay permission and Accessibility. |

## Features

* **Screensaver switcher without a PC**: choose any installed `DreamService` screensaver from a list (Sofadrop and your original TV screensaver are badged and sorted first), plus a configurable idle delay (2, 5, 10, 15 or 30 minutes). A **Test Sofadrop screensaver now** action launches it immediately.
* **Undo & restore**: one action restores your original screensaver, disables Companion's Accessibility service, clears mapped buttons and removes Companion's saved settings.
* **Restore after TV updates**: Companion remembers your chosen screensaver and re-applies it after a reboot or app update if the system reset it (`BootReceiver`). The toggle is shown on Fire OS 6 / 7 and Google TV.
* **Fire OS 8 Ambient Experience replacement**: watches for Ambient Experience launching on idle (ignoring its settings and onboarding screens, with a 2.5 s cooldown) and opens Sofadrop's screensaver over it. Pressing Back returns to the launcher.
* **Remote shortcuts for Sofadrop**: map a remote button to **Open current wallpaper's title** or **Start Sofadrop screensaver**, with **short press** or **long press (0.5 s)**. The same button can trigger one action on a short press and the other on a long press.
  * Works through an `AccessibilityService` key filter (no low-level `EVIOCGRAB` input capture), so it coexists with **Home Redirect**, Projectivy and other remappers.
  * **Launcher only** scope by default (Monet, Projectivy, Google TV, Amazon and other registered launchers), or **Anywhere**.
  * Conflict handling clears the other shortcut when you assign the same button and trigger; navigation, Back, Home, Volume and Power keys are reserved.
* **Guided setup wizard**: detects your TV type and walks through the right connection steps (phone QR, on-TV self-ADB or system screensaver settings), with a summary to review anything still pending.
* **Diagnostics**: a single screen with TV model, permissions, Accessibility state, Sofadrop version, screensaver settings, timeout and installed `DreamService`s — handy to photograph if something fails. It leaves out your IP address and unrelated apps.
* **Self-updates from GitHub Releases**: checks for a newer release of `rfmarcos/sofadrop-companion`, shows the release notes and installs the APK through Android's installer.
* **English and Spanish** interface.

## Installation

1. On your TV, install **[Sofadrop](https://github.com/rfmarcos/sofadrop)** first if you want to use Sofadrop's screensaver and remote-shortcut actions (Companion can still switch to any other installed screensaver without it).
2. Install **Sofadrop Companion** using [Downloader](https://www.aftvnews.com/downloader/) with code **`5452369`**, or download the latest APK: [**sofadrop-companion.apk**](https://github.com/rfmarcos/sofadrop-companion/releases/latest/download/sofadrop-companion.apk).
3. Open **Sofadrop Companion** and follow the guided setup.

Requires **Android 7.1 or later** (`minSdk 25`).

> **Google Play Protect** may block the APK's install. Choose **More details → Install anyway**.

## Permissions & privacy

Companion has no accounts, no analytics and no tracking. It stores its settings locally on the TV and only contacts GitHub Releases to check for updates. The diagnostics screen is generated on-device and never includes your IP address.

| Permission / access | Why Companion uses it |
|---|---|
| `WRITE_SECURE_SETTINGS` (special, granted by the setup step) | Change the system screensaver (`screensaver_components`, default screensaver, enabled flag), Fire TV's contextual idle timeout, turn Companion's Accessibility service on/off, and restore the original values on Undo. |
| `WRITE_SETTINGS` (granted during setup) | Change the screen-off / idle timeout (`SCREEN_OFF_TIMEOUT`). |
| `SYSTEM_ALERT_WINDOW` (Overlay) | Required on Fire OS 8 so Companion can bring Sofadrop's screensaver on top of Ambient Experience when the TV goes idle. |
| Accessibility service (`CompanionAccessibilityService`) | Watches only window changes (to know when you are in the launcher and when Ambient Experience starts on Fire OS 8) and filtered remote key events for your shortcuts. It never reads screen text or content. |
| VPN permission (system prompt) + `BIND_VPN_SERVICE` | On-TV Fire OS / Android TV < 11 self-ADB setup. The VPN is only a short-lived local loopback to the TV itself; it routes a single made-up address (`10.99.0.2`), closes as soon as setup finishes, and no other traffic goes through it. An always-on VPN blocks this setup, so Companion falls back to manual ADB commands. |
| `INTERNET`, `ACCESS_NETWORK_STATE` | Check GitHub Releases for updates, serve the temporary local pairing page on your Wi-Fi, and detect active VPNs before on-TV setup. |
| `ACCESS_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE` | Discover the TV's Wireless Debugging ports via mDNS during Google TV QR pairing. |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | Show a temporary notification while on-TV ADB setup or the phone QR pairing server is running. |
| `RECEIVE_BOOT_COMPLETED` | Restore your screensaver and re-enable Accessibility after a reboot or app update (`BOOT_COMPLETED` / `MY_PACKAGE_REPLACED`). |
| `REQUEST_INSTALL_PACKAGES` ("Install unknown apps") | Let the built-in updater hand the downloaded GitHub release APK to Android's installer. |

The phone QR pairing page is served only on your local network, protected by a random token, and stops when the dialog closes or after 10 minutes. During pairing, your phone sends the 6-digit Wireless Debugging code only to the TV's local page.

## Support

Sofadrop Companion is free and open source. If you find it useful, you can [buy me a coffee on Ko-fi](https://ko-fi.com/rfmarcos). Bug reports and ideas are welcome in the [issues](https://github.com/rfmarcos/sofadrop-companion/issues).

## Credits

* The on-TV self-ADB bridge (`AdbVpnService`, `AdbClient`, `MiniTcp`, etc.) is based on **Stickman** by Mohamed Nofal ([github.com/MohamedNofal/stickman](https://github.com/MohamedNofal/stickman)), via Glass Pro Launcher's `AdbVpnService` ([github.com/kennethlo321/glass-pro-launcher](https://github.com/kennethlo321/glass-pro-launcher)), under the MIT License ([LICENSE-stickman.txt](app/src/main/java/com/rfmarcos/sofadrop/companion/adb/LICENSE-stickman.txt)).
* Google TV wireless pairing uses **[libadb-android](https://github.com/MuntashirAkon/libadb-android)** by Muntashir Al-Islam (dual-licensed GPL-3.0-or-later / Apache-2.0).
* **[Nunito](https://github.com/googlefonts/nunito)** font (SIL Open Font License 1.1).

Sofadrop and Sofadrop Companion are independent projects. Names and logos belong to their owners.

## License

MIT. See [LICENSE](LICENSE). Build instructions are in [BUILDING.md](BUILDING.md).
