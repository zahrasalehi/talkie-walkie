# Talki-Walkie — Feature Implementation Plan

**Date:** 2026-06-13  
**Scope:** 5 feature areas across the Android app

---

## Overview

The app is a WiFi-based push-to-talk (PTT) walkie-talkie for Android (Kotlin, single-activity/multi-fragment,
no Compose, raw UDP + mDNS). The five features below will be implemented in order of dependency.

---

## Feature 1 — Long-Press for Always-On Mic

**Current behavior:** PTT button must be held continuously to transmit. Release = stop transmitting.

**Goal:** A long-press (≥ 600 ms) toggles the mic into a "voice-activated / always-on" lock state.
A normal tap/short-press keeps the current hold-to-talk behavior.

### What changes

| File | Change |
|------|--------|
| `LobbyFragment.kt` | Add `OnLongClickListener` + `GestureDetector` on PTT button. Toggle a `lockedOn: Boolean` state. |
| `LobbyViewModel.kt` | Add `micMode: StateFlow<MicMode>` enum (`PTT`, `LOCKED`). Expose `toggleLock()`. |
| `res/layout/fragment_lobby.xml` | Add a small "lock" indicator badge above the PTT button that is visible only in LOCKED mode. |
| `res/drawable/` | Add `ic_lock.xml` vector for the lock badge. |
| `res/values/strings.xml` + `values-fa/` | Add strings: `"Long-press to lock mic"`, `"Mic locked – tap to release"`. |

### Behavior detail
- **Short press & hold** → classic PTT (same as today).
- **Long press** → mic locks on; button turns amber (`#FF8F00`) and badge shows lock icon.
- **Tap while locked** → releases lock, returns to PTT mode.
- Haptic feedback (`HapticFeedbackConstants.LONG_PRESS`) on lock activation.
- Tour slide added (see Feature 4).

---

## Feature 2 — Simultaneous Talking (Full-Duplex)

**Current behavior:** Already sends and receives at the same time on the network layer (UDP is bidirectional).
The bottleneck is the `AudioPlayback` singleton: all incoming peers share one `AudioTrack`, so packets from
multiple peers are played sequentially as they arrive from a single receive loop.

**Goal:** True concurrent playback — each peer's audio plays simultaneously without interruption.

### What changes

| File | Change |
|------|--------|
| `AudioPlayback.kt` | Replace singleton `AudioTrack` with a `ConcurrentHashMap<String, AudioTrack>` keyed by peer IP. Each peer gets its own `AudioTrack` instance created on first packet, destroyed after 1 s of silence. |
| `VoiceSession.kt` | Tag each received UDP packet with the sender's `InetAddress`. Pass `(peerKey, chunk)` pairs to the new per-peer playback API instead of a shared write call. |
| `AudioConstants.kt` | No change (same format for all tracks). |
| `LobbyViewModel.kt` | No change needed — talking indicators already tracked per-peer. |

### Behavior detail
- Each `AudioTrack` runs in `STREAM_MODE` (already used today), so mixing is handled by the Android audio mixer — no manual mixing required.
- `USAGE_MEDIA` + `CONTENT_TYPE_SPEECH` retained on each track.
- Max 9 simultaneous tracks (hard limit from max-peer count already enforced by `PeerDiscovery`).
- Idle tracks (no packet for 1 000 ms) are stopped and released to reclaim memory.

---

## Feature 3 — Background Mode (Foreground Service)

**Current behavior:** App must stay in foreground; closing or switching away stops all audio.

**Goal:** A dedicated "background mode" button that starts a `ForegroundService` keeping mic/network alive
while the user switches to other apps. A persistent notification acts as the return-to-app affordance and
provides a "stop" action.

### What changes

| File | Change |
|------|--------|
| `WalkieService.kt` *(new)* | `Service` subclass. Binds `VoiceSession` + `AudioCapture`/`AudioPlayback`. Posts a persistent notification with "Open app" and "Stop" actions. |
| `AndroidManifest.xml` | Declare `<service android:name=".WalkieService" android:foregroundServiceType="microphone" />`. Add permissions: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE`. |
| `LobbyFragment.kt` | Add a background-mode FAB or toolbar icon. Tapping it calls `startForegroundService(Intent(…, WalkieService))` and minimizes the app. If service is already running: bring app back. |
| `LobbyViewModel.kt` | Expose `isBackgroundModeActive: StateFlow<Boolean>` bound to service connection state. |
| `res/layout/fragment_lobby.xml` | Add FAB (`@drawable/ic_background_mode`) in bottom-right corner. |
| `res/drawable/ic_background_mode.xml` | New vector: phone with waves/signal icon. |
| `res/values/strings.xml` + `values-fa/` | Notification channel name, notification title, "Open app", "Stop" action labels, FAB content description. |
| `res/xml/` | Notification channel created in `WalkieService.onCreate()`. |

### Notification spec
- **Channel:** `talki_bg` — importance HIGH so it's visible in status bar.
- **Icon:** `ic_launcher_foreground` tinted green.
- **Title:** "Talki-Walkie is active" / "تالکی‌واکی فعال است"
- **Text:** Peer count + talking state, updated every 5 s via `startForeground()` refresh.
- **Actions:** [Open App] [Stop]

### Lifecycle
- Service is bound + started: stops when user presses "Stop" in notification OR returns to app and taps the FAB again (toggle off).
- `onTaskRemoved()` keeps service alive (app swiped from recents does NOT kill service).
- `ViewModel` detects service death and updates FAB state.

---

## Feature 4 — Brand Refresh + Farsi Logo + Tour Slides

### 4a — Brand rename

**New English name:** **WalkieTalki** (reversed, cleaner, memorable)  
**New Farsi name:** **واکی‌تالکی**

| File | Change |
|------|--------|
| `res/values/strings.xml` | `app_name` → `"WalkieTalki"` |
| `res/values-fa/strings.xml` | `app_name` → `"واکی‌تالکی"` |
| `AndroidManifest.xml` | `android:label="@string/app_name"` (already references string — no change needed) |
| `res/mipmap-anydpi-v26/ic_launcher_foreground.xml` | Redesign vector: replace plain mic with a stylized walkie-talkie radio handset silhouette, keeping green (#4CAF50) accent. |
| `res/values/strings.xml` | Update NSD service type comment; no code change needed (service type stays `_talkiwalkie._tcp` for compatibility). |

### 4b — Farsi logo

The Farsi app name (واکی‌تالکی) is currently only a string. A dedicated branded wordmark drawable will be added
for use in the tour and splash/header.

| File | Change |
|------|--------|
| `res/drawable/ic_logo_fa.xml` | New vector: "واکی‌تالکی" styled text in Vazirmatn-like bold strokes with green underline accent. (Vector path — no custom font file needed at this stage; fallback to system Farsi font via `<text>` in SVG-exported path.) |
| `res/drawable/ic_logo_en.xml` | Matching English wordmark vector "WalkieTalki" for use alongside the Farsi one. |

### 4c — Extended tour (new slides for new features)

**Current tour:** 3 slides.  
**New tour:** 6 slides (original 3 + 3 new ones for the new features).

The tour is shown only on first launch but will be **reset** (`tour_shown = false`) on this app upgrade so
existing users see the new slides.

| Slide | Title (EN) | Title (FA) | Body (EN) | Body (FA) | Icon |
|-------|-----------|-----------|-----------|-----------|------|
| 1 (existing) | Talk over WiFi | صحبت روی وای‌فای | No internet needed… | … | `ic_wifi` |
| 2 (existing) | Auto-discover | کشف خودکار | … | … | `ic_group` |
| 3 (existing) | Hold to Talk | نگه دار برای صحبت | … | … | `ic_mic` |
| **4 (new)** | **Lock Mic** | **قفل میکروفون** | Long-press the button to keep mic on without holding | برای فعال نگه داشتن میکروفون بدون نگه داشتن، دکمه را طولانی فشار دهید | `ic_lock` |
| **5 (new)** | **Talk Together** | **همزمان صحبت کنید** | Everyone can talk at the same time — no waiting | همه می‌توانند همزمان صحبت کنند — بدون انتظار | `ic_group_talk` (new) |
| **6 (new)** | **Background Mode** | **حالت پس‌زمینه** | Keep the channel open while you use other apps. Lock your mic first if you want to talk with a locked screen. | کانال را هنگام استفاده از برنامه‌های دیگر باز نگه دارید. اگر می‌خواهید با صفحه قفل‌شده صحبت کنید، ابتدا میکروفون را قفل کنید. | `ic_background_mode` |

> **Slide 6 detail:** This slide explicitly teaches the mic-lock + background combo. It shows a two-step
> visual: (1) long-press mic icon → (2) background mode icon. Body text: *"To talk while your screen is
> locked, long-press the mic button first to lock it on, then activate Background Mode."*

| File | Change |
|------|--------|
| `TourFragment.kt` | Add 3 slides to `ViewFlipper`; update dot indicator count; update `slide_count` reference. |
| `res/layout/fragment_tour.xml` | Add 3 new `<include>` layout children. Dot row: 6 dots. |
| `res/layout/tour_slide_*.xml` | 3 new layout files (same template as existing slides). |
| `res/layout/tour_slide_6.xml` | Two-step illustration: lock-mic icon → arrow → background-mode icon, stacked vertically above the body text. |
| `res/values/strings.xml` | 6 new string keys for new slide titles + bodies. |
| `res/values-fa/strings.xml` | Farsi translations for the 6 new keys. |
| `res/drawable/ic_group_talk.xml` | New vector: two mic icons side-by-side with sound waves. |
| `App.kt` or migration logic | On version upgrade, clear `tour_shown` so existing users see the new slides. |

### 4d — Background Mode soft hint (in-context explanation)

When the user taps the background mode FAB **for the first time**, before activating the service, a
`MaterialAlertDialog` (soft, dismissible) appears with a friendly tip:

> **"Tip: Want to talk while your screen is locked?"**
> Long-press the mic button to lock it on first, then Background Mode will keep transmitting even when you
> switch apps or lock your phone. You can unlock it any time by tapping the mic button.
>
> [**Got it**]  [**Lock Mic & Go**]

- **"Got it"** → dismisses dialog, starts background service normally.
- **"Lock Mic & Go"** → activates mic lock first, then starts background service and minimizes app.
- Dialog is shown only once (persisted via `SharedPreferences` key `bg_hint_shown`).
- Farsi translation added to `values-fa/strings.xml`.

| File | Change |
|------|--------|
| `LobbyFragment.kt` | Check `bg_hint_shown` before starting service; show `MaterialAlertDialog` if false; handle both actions. |
| `res/values/strings.xml` | Add hint dialog title, body, and both button labels. |
| `res/values-fa/strings.xml` | Farsi translations for the hint dialog strings. |

---

## Feature 5 — Light/Dark Mode UI Polish

**Current state:** Basic Material3 theme with color overrides. Several hardcoded colors leak through;
contrast ratios in some states are sub-optimal; peer list items and the PTT section lack proper surface
elevation tinting in dark mode.

### Target improvements

| Area | Issue | Fix |
|------|-------|-----|
| PTT button idle | `#388E3C` on white is low contrast in some font sizes | Switch to `?attr/colorPrimary` so theme drives it |
| Peer list background | Item uses hardcoded `@color/surface_card` which doesn't update on theme switch without restart | Replace with `?attr/colorSurface` + `?attr/colorSurfaceVariant` |
| Transmitting badge | `"● TRANSMITTING"` text uses hardcoded `#D32F2F` | Use `?attr/colorError` |
| Lock badge (new) | Amber hardcoded | Add `color_locked` in `colors.xml` + `values-night/colors.xml` |
| Empty-state spinner | `@color/accent_green` hardcoded tint | Use `?attr/colorPrimary` |
| Tour backgrounds | Slide backgrounds hardcoded white | Use `?android:windowBackground` |
| Settings bottom sheet | Radio buttons lack checked-state tint | Add `colorControlActivated` in theme |
| Status bar color | Already correct (transparent + window light flag) | No change |
| Header background | Correct via theme | No change |

### Files changed

| File | Change |
|------|--------|
| `res/values/colors.xml` | Add `color_locked`, remove unused hardcoded values |
| `res/values-night/colors.xml` | Add `color_locked` dark variant |
| `res/values/themes.xml` | Set `colorPrimary`, `colorSecondary`, `colorSurface`, `colorSurfaceVariant`, `colorError` consistently; add `colorControlActivated` |
| `res/values-night/themes.xml` | Mirror theme attribute additions for dark palette |
| `res/layout/fragment_lobby.xml` | Replace hardcoded color attributes with theme attributes |
| `res/layout/item_peer.xml` | Replace hardcoded color attributes with theme attributes |
| `res/layout/fragment_tour.xml` | Replace hardcoded backgrounds |
| `res/drawable/bg_ptt_idle.xml` | Use `?attr/colorPrimary` instead of hardcoded green |
| `res/drawable/bg_ptt_active.xml` | Use `?attr/colorError` instead of hardcoded red |

---

## Implementation Order

```
Feature 5 (theme groundwork) ──► Feature 1 (lock mic) ──► Feature 2 (full-duplex audio)
                                                                    │
Feature 3 (background service) ◄────────────────────────────────────┘
                    │
Feature 4 (brand + tour) ◄── depends on Feature 3 icon + Feature 1 icon existing
```

1. **Feature 5 first** — all new UI components will use the corrected theme attributes from the start.
2. **Feature 1** — self-contained UI + ViewModel change, no service needed.
3. **Feature 2** — audio layer only, no UI change.
4. **Feature 3** — service layer + notification + FAB.
5. **Feature 4** — brand + drawables + tour (uses icons from F1 + F3).

---

## Files Created (new)

| Path | Purpose |
|------|---------|
| `app/src/main/java/com/talkiwalkie/WalkieService.kt` | Foreground service |
| `app/src/main/res/drawable/ic_lock.xml` | Lock icon for locked-mic badge |
| `app/src/main/res/drawable/ic_background_mode.xml` | Background mode FAB icon |
| `app/src/main/res/drawable/ic_group_talk.xml` | Tour slide 5 icon |
| `app/src/main/res/drawable/ic_logo_fa.xml` | Farsi wordmark vector |
| `app/src/main/res/drawable/ic_logo_en.xml` | English wordmark vector |
| `app/src/main/res/layout/tour_slide_4.xml` | Lock mic tour slide |
| `app/src/main/res/layout/tour_slide_5.xml` | Talk together tour slide |
| `app/src/main/res/layout/tour_slide_6.xml` | Background mode tour slide |

---

## Permissions Added

```xml
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_MICROPHONE" />
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
```

`POST_NOTIFICATIONS` requires runtime grant on API 33+. Will be requested alongside existing permissions
in `MainActivity.kt`.

---

## Out of Scope for This Plan

- Push-to-talk over cellular / internet (needs relay server)
- End-to-end encryption
- Contact list / peer history
- Audio recording / playback of sessions
- iOS version
