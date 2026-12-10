> [!NOTE]
> **Project Archived / Discontinued**  
> This project is no longer actively maintained. With the release of **[Wayfinder v1.5](https://github.com/Thor-Wayfinder/thor-wayfinder/releases/tag/v1.5)**, most of the docked controller, virtual mouse, and quick-panel features Dockside was built to solve are now natively supported there.  
> The repository remains open-source under GPLv3 for personal use, inspiration, or reference (including the native AYN Thor shell commands, thermal watchdog, and pure-Kotlin overlay architecture).

<div align="center">

# ⚓ Dockside

**A Steam Big Picture-inspired controller overlay & quick-access menu for the AYN Thor in docked mode.**

<p>
  <img src="https://img.shields.io/badge/Kotlin-Pure%20Kotlin-FF6B00?style=for-the-badge&logo=kotlin&logoColor=white&labelColor=282A36" alt="Kotlin" />
  <img src="https://img.shields.io/badge/UI-Native%20Android%20Views-FF6B00?style=for-the-badge&logo=android&logoColor=white&labelColor=282A36" alt="Android Views" />
  <img src="https://img.shields.io/badge/Device-AYN%20Thor-FF6B00?style=for-the-badge&logoColor=white&labelColor=282A36" alt="AYN Thor" />
  <img src="https://img.shields.io/badge/Shizuku-Not%20Required-FF6B00?style=for-the-badge&logoColor=white&labelColor=282A36" alt="No Shizuku" />
  <img src="https://img.shields.io/badge/License-GPLv3-FF6B00?style=for-the-badge&logo=gnu&logoColor=white&labelColor=282A36" alt="License GPLv3" />
  <img src="https://img.shields.io/badge/Status-Archived-6272A4?style=for-the-badge&logoColor=white&labelColor=282A36" alt="Status: Archived" />
</p>

Triggered by the Xbox **Guide** button (or equivalent physical button) when connected to a **dock/TV**.  
Built from scratch in **pure Kotlin** with **native Android Views** and a **Frosted Glass (Glassmorphism)** UI—zero heavy UI frameworks, ultra-lightweight footprint.

</div>

---

## ✨ Key Features

### 1. Native Mirroring & Docked Mode Fix (`Display #0`)
- **Black-Screen & Focus Fix:** Renders the overlay directly on the primary display (`Display.DEFAULT_DISPLAY` / `#0`), letting the AYN Thor's `SurfaceFlinger` compositor mirror `#0` natively to the external TV (`DP Screen`).
- Guarantees full D-Pad and left-stick focus, prevents background app freezes, and renders the translucent glass theme cleanly on TVs without black artifact blocks.

### 2. LMKD Anti-Kill Protection (`Foreground Service` + `OOM Score -1000`)
- **Silent Foreground Service:** `DocksideService` runs as a foreground service with a discreet notification channel (`IMPORTANCE_MIN`).
- **Privileged OOM & Doze Exemption:** Automatically applied on startup and dock connection via native shell:
  ```bash
  dumpsys deviceidle whitelist +com.vini.dockside
  echo -1000 > /proc/$pid/oom_score_adj
  ```
  Keeps the overlay immune to Android's Low Memory Killer while running heavy PC/Steam titles through **GameNative** and **GameHub**.

### 3. Native AYN Thor Privileged Backend (No Shizuku)
- **Zero Shizuku Dependencies:** All Shizuku libraries and permissions have been completely removed.
- **`ThorNativeShell`:** Executes privileged system and `sysfs` commands directly through the AYN Thor's native firmware backend (with automatic `su` fallback on rooted devices).
- **Verification Logging:** Every executed command logs its exit code, `stdout`, and `stderr` to `KeyLog` for immediate hardware verification.

---

## ⚡ Top Quick Panel (3×2 Grid)

| Action | Behavior |
| :--- | :--- |
| **Wi-Fi** | Toggles Wi-Fi directly via native shell (`svc wifi enable/disable`). |
| **Bluetooth (BT)** | Displays live Bluetooth status (highlighted when active) with a direct shortcut to pairing settings. |
| **Direct Power** | Toggles battery bypass charging (`charging_bypass`). |
| **80% Charge Limit** | Toggles the 80% battery charge cap (`charge_limit_80` / `charge_control_limit_max`). |
| **Mouse Mode** | Activates the virtual controller mouse immediately. |
| **Power** | Opens the power modal (**Sleep** / **Reboot** / **Shutdown**). |

---

## 📑 3-Tab Navigation (`LB` / `RB`)

### Tab 1 — Controls
- **Resume** — Closes the overlay and returns to the active game/app.
- **Switch App (`Alt+Tab`)** — Instant toggle to the previous app.
- **Home Screen** — Returns directly to your launcher.
- **Close Current App** — Force-stops the foreground app (`am force-stop`) via native shell.
- **Quick Apps `>`** — Opens a sub-panel of pinned favorite apps with a `+ Add App` modal.

### Tab 2 — System
- **Volume** — Fine 5% step control + Mute (`GlassSlider` style).
- **Audio Output** — Quick shortcut to the HDMI / Bluetooth audio output picker.
- **Turn Off Internal Screen** — Zeros the Thor's built-in display brightness *(Safety Rule: automatically turns the screen back on when undocked)*.
- **Performance Profile** — Cycles between *Standard*, *Performance*, and *High Performance* with `[perf]` read-back verification and fan safety enforcement.
- **Fan Mode** — Cycles *Off*, *Quiet*, *Smart*, *Sport*, and *Custom*, with a visual lock indicator whenever thermal protection is active.

### Tab 3 — Options
- **Do Not Disturb (DND)** — Toggles system DND mode.
- **Sleep Timer** — Auto-sleep timer (*Off*, *30 min*, *60 min*).
- **Per-App Auto-Profile** — Binds performance and fan profiles automatically to the foreground game's package name.
- **Thermal Protection** — Monitors SoC temperature; at **≥ 85 °C**, forces the fan into *Sport* mode and locks manual fan changes for 2 minutes.
- **Xbox Controller Only (P1)** — Isolates the Thor's built-in controls so the external Xbox controller is recognized as Player 1 *(Safety Rule: automatically re-enables internal controls if the Xbox controller disconnects or the console is undocked)*.
- **Telemetry HUD** — Shows a floating telemetry pill in the bottom-right corner only while the overlay is open.
- **PC Mini-Pad `>`** *(Conditional)* — Appears **only** when the foreground app belongs to **GameNative**, **GameHub**, or **DroidDeck**.

---

## 🎵 Floating Media Card & 🖱️ Virtual Mouse

### Floating Media Card (`DocksideMediaListener`)
- **MediaSession Integration:** Powered by `NotificationListenerService` to control active sessions from Spotify, YouTube, Crunchyroll, and other media apps.
- **High-Contrast Design:** Dark opaque floating card (`#E00F141E` / `#F0162030` focused) engineered to stay legible over any game or bright white background.
- **Reactive Controls:** Visual prompts `[LB] ◄◄`, `[A/R2] ▶/❚❚` (live playback state), and `[RB] ►►`. Press `Y` to focus the card; press `R2` to toggle play/pause from anywhere in the overlay.
- **One-Click Setup:** Friendly startup prompt in `MainActivity` to grant notification access without digging through Android settings.

### Virtual Mouse Mode (`MouseController.kt`)
- **60 FPS Pointer:** Left stick moves the cursor (scaled to 1% of screen size), `RT`/`R2` performs tap/click, `LT`/`L2` triggers Back, and the right stick handles smooth page scrolling.
- **Zero Obstruction:** Automatically hides the menu panel and clears window dim/blur (`FLAG_NOT_TOUCHABLE`), keeping the screen 100% unobstructed.

---

## 📂 Project Structure

```text
com.vini.dockside/
├── DockDetector.kt          # Dynamic external display & dock state detection
├── DocksideMediaListener.kt # NotificationListenerService for MediaSession control
├── DocksideService.kt       # AccessibilityService, Foreground Service, OOM & thermal monitor
├── GamepadFilter.kt         # Xbox controller filtering & identification (VID 0x045e / 0x2020)
├── KeyLog.kt                # In-memory ring log buffer & Logcat output ("DocksideDiag")
├── MainActivity.kt          # Calibration/test UI & notification permission prompt
├── MenuController.kt        # 3-tab state machine, navigation, modals, media card & PC Mini-Pad
├── MenuOverlay.kt           # TYPE_ACCESSIBILITY_OVERLAY rendering (panel, cards, HUD & modals)
├── MouseController.kt       # 60 FPS virtual cursor, click & smooth scroll logic
├── MouseCursorView.kt       # Custom cursor drawing (1% screen scale)
├── Prefs.kt                 # SharedPreferences persistence (profiles, pinned apps, toggles)
├── PrivilegedShell.kt       # Native AYN Thor privileged shell execution backend
└── SystemActions.kt         # Hardware actions (read-back perf, fan, display, bypass, 80% cap, media)
```

---

## 🛠️ Diagnostics & Telemetry (Logcat)

Monitor Dockside's real-time execution logs via ADB:

```bash
adb logcat -s DocksideDiag
```

| Tag | Description |
| :--- | :--- |
| `[win]` | Window state, display assignment, and focus (`hasWindowFocus=true`). |
| `[key]` | Gamepad key interception and D-Pad/stick routing. |
| `[oom]` | Foreground service promotion and `oom_score_adj` status. |
| `[perf]` | Performance profile switching and hardware read-back verification. |

---

## 🚀 Build & Install

Compile and deploy the debug APK directly to a connected AYN Thor:

```bash
# Build the debug APK
./gradlew app:assembleDebug

# Install on the connected device
./gradlew app:installDebug
```

---

## 📄 License

This project is open-source software licensed under the **GNU General Public License v3.0 (GPLv3)**.  
Built independently for the **AYN Thor** handheld console.
