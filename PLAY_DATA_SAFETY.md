# Google Play — Data Safety form answers

Use this as a fill-in guide for **Play Console → App content → Data safety**. The answers
below match what the app actually does (verified against the code: mic capture + raw‑UDP
peer-to-peer audio on the local Wi‑Fi network, no servers, no analytics, no trackers).

> Principle: declare honestly. Under-declaring is what gets apps removed. This app
> transmits voice and a display name **off the device to other users**, so those two
> data types must be declared — even though nothing is stored and there is no server.

---

## Section 1 — Data collection and security

| Question | Answer | Notes |
|---|---|---|
| Does your app collect or share any of the required user data types? | **Yes** | Voice + display name are transmitted off the device to peers. |
| Is all of the user data collected by your app encrypted in transit? | **Yes** | Voice audio is encrypted with per-packet AES-256-GCM. |
| Do you provide a way for users to request that their data be deleted? | **No / Not applicable** | No data is stored off-device. Local data is removed by uninstalling. Choose "No" and rely on the policy text explaining there is nothing to delete remotely. |

---

## Section 2 — Data types to declare

Select **only** these two types. Leave everything else (Location, Financial info,
Contacts, Photos, Messages, Files, App activity, Web history, Device IDs, etc.) **unchecked** —
the app touches none of them.

### A. Audio → "Voice or sound recordings"

| Field | Answer |
|---|---|
| Collected | **Yes** (transmitted to peers in real time) |
| Shared | **No** (peer users are not a third-party company; not shared with any organization) |
| Processed ephemerally | **Yes** — audio is live-streamed and never stored |
| Required or optional for the user | **Required** (it is the core function) |
| Purpose | **App functionality** only |
| Used for tracking / advertising | **No** |

### B. Personal info → "Name"

This covers the display name broadcast for peer discovery (defaults to the device model
name if the user sets none).

| Field | Answer |
|---|---|
| Collected | **Yes** (broadcast to peers on the LAN) |
| Shared | **No** |
| Processed ephemerally | **No** (the name is stored locally on the user's own device) |
| Required or optional for the user | **Optional** (user can leave the default) |
| Purpose | **App functionality** only |
| Used for tracking / advertising | **No** |

---

## Section 3 — Privacy policy URL (required)

Play requires a **public privacy policy URL** because the app uses the microphone.

1. Publish `PRIVACY_POLICY.md` at a public URL (options below).
2. Paste that URL into **Play Console → App content → Privacy policy**.

Easy free hosting options:
- **GitHub Pages / Gist** — paste the policy, use the raw/published URL.
- **Google Sites** — free page under your Google account.
- Any static host you control.

---

## Quick recap of what to enter

- Collects data: **Yes**
- Encrypted in transit: **Yes** (AES-256-GCM per packet)
- Deletion request method: **No**
- Data types: **Voice or sound recordings** + **Name** (both: collected, not shared,
  app functionality, no tracking)
- Privacy policy URL: **required** — host `PRIVACY_POLICY.md` and link it.

---

## Note on encryption

Voice traffic is encrypted with per-packet AES-256-GCM. The key is currently shared by
all installs of the app, so it stops passive eavesdroppers on the local Wi‑Fi but not
someone who has the app itself. Deriving the key from a user-entered channel code would
upgrade this to real per-channel privacy without changing the wire format — ask if you
want that.
