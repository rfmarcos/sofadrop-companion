# Technical Plan — Sofadrop Companion

## 1. Contract Already Implemented in `sofadrop`

Located in `C:\Users\Ruben\Documents\Code\sofadrop`:
* **Open current wallpaper's title:**
  * Action: `com.rfmarcos.sofadrop.ACTION_OPEN_CURRENT_WALLPAPER` → `com.rfmarcos.sofadrop.WallpaperActionActivity`
  * Resolves `WallpaperContentProvider.lastShownPath(context)` (persisted to `files/wallpapers/last_shown.txt`, supporting `.jpg` and scrolling `.mp4`), looks up `StoredWallpaper` via `WallpaperStore.findByServedPath(...)`, launches the best `ClickTargets.candidates(...)` intent, and finishes immediately with a translucent no-history theme (`Theme.Sofadrop.Translucent`).
  * *(Note: focused cards open directly with `OK` in the launcher, so tracking focused cards separately is not needed).*
* **Launch Sofadrop screensaver directly:**
  * Activity: `com.rfmarcos.sofadrop/.SofascreenActivity` (`exported="true"`, `excludeFromRecents="true"`, holds `FLAG_KEEP_SCREEN_ON`).

---

## 2. Validated Device Findings (Fire OS 8.1.8.6 — `AFTKRT` 4K Max 2nd gen)

Tested empirically via ADB:
* `screensaver_components` / `screensaver_default_component` can be written via ADB without `SecurityException`, **but Fire OS 8 ignores them** (`DreamManagerService` is intercepted by `AmbientManagerService` → `com.amazon.tv.ftvambient/.AmbientExperienceService`).
* `ambient_experience_enabled=0` is accepted, **but Fire OS still starts `AmbientExperienceService`**, which logs *"Going to sleep because Ambient is disabled through settings"* and sends the TV straight to sleep (`mWakefulness=Asleep`) rather than falling back to `DreamService`.
* **Launching `SofascreenActivity` on top of active `Ambient Experience` works cleanly:** `com.amazon.tv.ftvambient/.MainActivity` requests framework exit from Ambient (`DREAMING_STOPPED`, `onDestroy`), and pressing `Back` returns directly to the launcher (`com.klevico.monet/.HomeActivity`) with zero flicker or redirect loop.
* **`SofascreenActivity` + `FLAG_KEEP_SCREEN_ON` prevents Ambient Experience & sleep:** held `SCREEN_BRIGHT_WAKE_LOCK` (`mWakefulness=Awake`, `mCurrentDreamToken=null`) cleanly past shortened `screen_off_timeout` (15 s) and `ambient_inactivity_to` (20 s).

---

## 3. Platform Flows

| Platform | One-time setup (no PC) | Screensaver activation |
|---|---|---|
| **Android TV** (classic) | None needed | Open system screensaver picker (`ACTION_DREAM_SETTINGS` / `ACTION_SETTINGS`) |
| **Fire OS 7** | On-TV self-ADB via `AdbVpnService` (10.99.0.1 ↔ 10.99.0.2:5555, MIT code from Stickman/Home Redirect) + grant `WRITE_SECURE_SETTINGS` | Write `screensaver_components`, `screensaver_default_component`, `screensaver_enabled`, `contextual_screen_off_timeout` (`DreamService` list via `PackageManager.queryIntentServices`) |
| **Google TV (Android 12/14+)** | Local HTTP server + QR shown on TV; phone browser opens web UI; mDNS discovers `_adb-tls-pairing._tcp` & `_adb-tls-connect._tcp`; `libadb-android` pairs with 6-digit code over `localhost` + grants `WRITE_SECURE_SETTINGS` | Write `screensaver_components` (all installed `DreamService`s listed, Sofadrop + original TV highlighted) + timeout; optional boot self-heal |
| **Fire OS 8.1+** | On-TV self-ADB via `AdbVpnService` → grant `WRITE_SECURE_SETTINGS`, `SYSTEM_ALERT_WINDOW` (`appops`), and enable Companion's `AccessibilityService` | `AccessibilityService` watches `TYPE_WINDOW_STATE_CHANGED` for `com.amazon.tv.ftvambient` / `.MainActivity` and starts `com.rfmarcos.sofadrop/.SofascreenActivity` (+ configurable Fire OS timeout via `WRITE_SECURE_SETTINGS`) |

Fallback on Fire OS / Google TV when always-on VPN blocks self-ADB: display pre-filled `adb connect` / `adb pair` commands for PC/Termux.

---

## 4. Remote Button Mapping

* Implemented inside the same `AccessibilityService` using `onKeyEvent` + `flagRequestFilterKeyEvents` (no `EVIOCGRAB` on `/dev/input`, so it never conflicts with Home Redirect or Stickman).
* Assignable actions (short/long press):
  1. **Open current wallpaper's title** (`com.rfmarcos.sofadrop.ACTION_OPEN_CURRENT_WALLPAPER`)
  2. **Start Sofadrop screensaver** (`com.rfmarcos.sofadrop/.SofascreenActivity`)
* Scope option: **Launcher only** (default, using active foreground package from `TYPE_WINDOW_STATE_CHANGED`) or **Anywhere**.
* Note for Fire TV users: if a key isn't delivered to `AccessibilityService` (Home or the 4 sponsored shortcut buttons), guide them to **Home Redirect** which can target Sofadrop's exported activities directly.

---

## 5. Ordered Milestones for v1

1. **Prototype on real Fire OS 8.1.8.6 (`AFTKRT`):** minimal Android TV app with `AdbVpnService` + `AccessibilityService` + `SYSTEM_ALERT_WINDOW` to verify background launch of `SofascreenActivity` over `com.amazon.tv.ftvambient/.MainActivity` matches the ADB test cleanly, plus `onKeyEvent` shortcut to `WallpaperActionActivity`.
2. **DreamService Switcher + Timeout + Auto-repair:** enumerate `android.service.dreams.DreamService`, remember original system screensaver, one-click switch/restore via `WRITE_SECURE_SETTINGS`, one-click Undo.
3. **Google TV QR + mDNS + `libadb-android` self-pairing:** embedded HTTP server, QR UI, mDNS discovery (`NsdManager`), TLS pairing & `WRITE_SECURE_SETTINGS` grant, tested on Google TV (Android 12/14).
4. **TV-first Leanback/Compose UI, GitHub self-updater, and `docs/SCREENSAVER.md` integration** in `rfmarcos/sofadrop` (kept out of Play Store APK binary UI, linked neutrally via `SCREENSAVER.md`).
