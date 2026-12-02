# UI/UX Overhaul — WalkieTalki

## What's Changing and Why

### Problem areas
1. **Name edit box** — raw `AlertDialog` + plain `EditText` looks outdated and clashes with the Material3 theme.
2. **Inconsistent buttons** — sizes jump between 28 dp, 32 dp, 48 dp with no visual logic.
3. **FAB overlap** — the background-mode mini-FAB floats above the peer list and looks tacked-on.
4. **Audio Boost in Settings** — a buried binary switch is the wrong UX for something as tactile as volume.

---

## Solution

### 1. Name Edit Dialog → Material3 `TextInputLayout`
Replace the bare `EditText` with a proper `TextInputLayout` (Outlined style) inflated via `dialog_edit_name.xml`.  
Result: rounded outline, floating hint label, consistent with the rest of the app's Material3 style.

### 2. Header Button Harmonization
All icon buttons normalized to **40 dp × 40 dp** with 8 dp padding (44 dp effective touch target).

| Before | After |
|--------|-------|
| Theme ☀ 32 dp | Theme ☀ 40 dp |
| Menu ⋮ 48 dp | Background 📶 40 dp |
| Edit ✏ 28 dp | Menu ⋮ 40 dp |

Background Mode is **moved from a floating FAB into the header** next to the menu button.  
- Inactive: icon tinted with `colorOnSurfaceVariant` (muted grey)  
- Active: icon tinted with `colorPrimary` (green)

Header bar becomes: `[☀/🌙]  ──────────────  [📶]  [⋮]`

### 3. Remove Audio Boost from Settings
The binary switch is removed from the Settings bottom sheet entirely.

### 4. Speaker Volume Slider on the Home Screen
A horizontal volume row lives permanently above the PTT button:

```
🔇/🔈/🔊  [─────────●──────────────────]
```

- **Range:** 0.5× (quieter) → 3.0× (amplified), default 1.0× (system normal)
- **Speaker icon** changes state automatically:
  - `< 0.7×` → muted icon (🔇)
  - `0.7×–1.5×` → low icon (🔈)
  - `> 1.5×` → high icon (🔊)
- **Floating label** shows "×1.3" while dragging the thumb
- **Persisted** in `SharedPreferences` as `volume_gain` (float) across restarts
- Replaces the old `audio_boost` boolean pref

---

## Fun Ideas for the Volume Experience (Backlog)

| Idea | Notes |
|------|-------|
| **Speaker pulse animation** | When a peer is actively talking, the speaker icon pulses gently in sync — pure `ObjectAnimator` on scale, no new dependencies |
| **Color-coded slider track** | Track shifts from blue-grey (< 1×) → green (1×) → amber (> 2×) using a gradient drawable or `setCustomThumbDrawable` |
| **Haptic notch at 1.0×** | A subtle vibration when the slider passes through the default point, similar to "snap" feedback on camera zoom |
| **Incoming waveform bar** | Replace the scanning spinner with an animated EQ/waveform that reacts to incoming audio amplitude — `AudioTrack` notification callbacks |
| **Per-peer volume** (long-term) | Long-press a peer card to set individual volume for that device |

---

## Layout Diagram

```
┌──────────────────────────────────────┐
│ [☀]  ───────────────────  [📶] [⋮]  │  ← Header  (all 40dp)
│ 👤  My Phone Name  [✏]              │  ← Name row
├──────────────────────────────────────┤
│                                      │
│        Peer list / Scanning…         │
│                                      │
├──────────────────────────────────────┤
│ 🔊  [──────────●────────────────]   │  ← Volume slider (NEW)
│                                      │
│          [ HOLD TO TALK ]            │  ← PTT button
└──────────────────────────────────────┘
```

---

## Files Changed

| File | Change |
|------|--------|
| `res/layout/fragment_lobby.xml` | Header 40dp buttons; add `btnBackground`; remove FAB; add volume row |
| `res/layout/bottom_sheet_settings.xml` | Remove Audio Boost section |
| `res/layout/dialog_edit_name.xml` | **New** — `TextInputLayout` for name edit |
| `res/drawable/ic_volume_high.xml` | **New** — speaker + two waves |
| `res/drawable/ic_volume_low.xml` | **New** — speaker + one wave |
| `res/drawable/ic_volume_mute.xml` | **New** — speaker + slash (muted) |
| `res/values/strings.xml` | Add `volume_label`; remove audio boost strings |
| `res/values-fa/strings.xml` | Farsi equivalents |
| `ui/LobbyFragment.kt` | Button refs → `btnBackground`; volume slider wiring; Material name dialog |
| `ui/SettingsBottomSheet.kt` | Remove audio boost binding |
| `ui/LobbyViewModel.kt` | `setAudioBoost` → `setVolumeGain(Float)`; add `volumeGain` to state |
| `network/VoiceSession.kt` | `setAudioBoost` → `setVolumeGain(Float)` |
