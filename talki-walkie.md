# Talki-Walkie

Android-only local WiFi walkie-talkie app. No internet required — all voice traffic stays on the local network.

---

## Core Concept

Users on the same WiFi network are automatically discovered and can talk to each other using a push-to-talk (PTT) button. No accounts, no servers, no pairing codes.

---

## Features

| Feature | Details |
|---|---|
| Max users | 10 per network |
| Transport | LAN only (WiFi) |
| Voice mode | Push-to-talk |
| Discovery | Automatic (mDNS / NSD) |
| Auth | None — same WiFi = same room |

---

## Screens

### 1. Home / Lobby
- Displays the connected WiFi SSID (e.g. "Connected to: HomeNetwork")
- Scanning spinner while discovering peers
- List of discovered users (device name + status dot: idle / talking)
- PTT button (large, center-bottom) — disabled until ≥1 peer is found

### 2. Permission Gate (first launch)
- Requests `RECORD_AUDIO` permission
- Requests `CHANGE_WIFI_MULTICAST_STATE` (needed for mDNS)
- If denied, shows rationale and re-prompt

---

## Architecture

```
talki-walkie/
├── app/
│   └── src/main/
│       ├── java/com/talkiwalkie/
│       │   ├── MainActivity.kt          # Single-activity host
│       │   ├── ui/
│       │   │   ├── LobbyFragment.kt     # Peer list + PTT button
│       │   │   └── LobbyViewModel.kt
│       │   ├── network/
│       │   │   ├── PeerDiscovery.kt     # NSD (mDNS) advertise + browse
│       │   │   └── VoiceSession.kt      # UDP audio send/receive
│       │   └── audio/
│       │       ├── AudioCapture.kt      # AudioRecord wrapper
│       │       └── AudioPlayback.kt     # AudioTrack wrapper
│       └── res/
│           └── layout/
│               └── fragment_lobby.xml
└── build.gradle
```

---

## Technology Choices

### Peer Discovery — Android NSD (Network Service Discovery)
- Built-in Android API (`android.net.nsd`)
- Broadcasts `_talkiwalkie._tcp` service over mDNS
- Each device advertises its name + UDP port on launch
- No external library needed

### Voice Transport — UDP Sockets
- Raw UDP for lowest latency (TCP retransmission kills PTT feel)
- Each peer has a known IP + port from NSD
- On PTT press: AudioRecord → opus/PCM chunk → UDP broadcast to all peers
- On receive: UDP → AudioTrack (played immediately)

### Audio Codec
- Start with raw PCM 16-bit, 16kHz mono (simple, zero latency)
- Upgrade path: Opus codec via `libopus` AAR for lower bandwidth

### Audio Focus
- Request `AUDIOFOCUS_GAIN_TRANSIENT` on PTT press
- Release on PTT release

---

## Permissions (`AndroidManifest.xml`)

```xml
<uses-permission android:name="android.permission.RECORD_AUDIO" />
<uses-permission android:name="android.permission.INTERNET" />
<uses-permission android:name="android.permission.ACCESS_WIFI_STATE" />
<uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
<uses-permission android:name="android.permission.CHANGE_WIFI_MULTICAST_STATE" />
```

---

## Data Flow

```
PTT pressed
    │
    ▼
AudioRecord.read() → PCM bytes
    │
    ▼
UDP Socket.send() ──► all peer IPs on same LAN
                              │
                              ▼
                        UDP recv thread
                              │
                              ▼
                        AudioTrack.write() → speaker
```

---

## Peer State Model

```kotlin
data class Peer(
    val name: String,       // device name from NSD
    val address: InetAddress,
    val port: Int,
    val isTalking: Boolean  // set when UDP audio arrives from this peer
)
```

- Max 10 peers enforced: discovery stops registering new peers at limit
- Peer removed from list after 5s of NSD service loss

---

## UI / UX Notes

- PTT button: large rounded rect, fills bottom third of screen
  - Idle: dark gray, label "HOLD TO TALK"
  - Pressed: accent color (green), label "TALKING..."
  - No peers: grayed out + tooltip "Waiting for others..."
- Peer list: RecyclerView, each row shows name + a mic icon that animates when that peer is transmitting
- WiFi name: shown in toolbar subtitle
- No settings screen needed for v1

---

## Build Setup

- **Language:** Kotlin
- **Min SDK:** 26 (Android 8.0) — NSD and AudioRecord stable here
- **Target SDK:** 35
- **Build system:** Gradle with Kotlin DSL
- **UI:** View-based (XML layouts) — no Compose to keep scope small

---

## Out of Scope (v1)

- Background service / running while app is minimized
- Notifications for incoming audio
- Multiple channels / rooms
- End-to-end encryption
- Internet relay fallback
- iOS / cross-platform support

---

## Implementation Order

1. Project scaffold (Android Studio, permissions, manifest)
2. WiFi SSID display (`WifiManager`)
3. NSD advertise + browse → peer list in UI
4. UDP socket layer (send/receive threads)
5. AudioRecord → UDP send on PTT hold
6. UDP receive → AudioTrack playback
7. Talking indicator per peer (detect incoming UDP packets)
8. Polish: limit enforcement, peer timeout, edge cases


keytool -genkeypair \
-keystore /home/z/Sources/talki-walkie/talkiwalkie-release.keystore \
-alias talkiwalkie \
-keyalg RSA \
-keysize 2048 \
-validity 10000 \
-storepass "efcb23a1d02a218e5b20586922750293538fec555d430ac4f3d83dcde9dc9291" \
-keypass "efcb23a1d02a218e5b20586922750293538fec555d430ac4f3d83dcde9dc9291" \
-dname "CN=TalkiWalkie, OU=Mobile, O=TalkiWalkie, L=Unknown, ST=Unknown, C=US" \
-storetype JKS 2>&1 && echo "Keystore created successfully"