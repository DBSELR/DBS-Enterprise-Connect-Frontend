# capacitor-ec-call

Native Capacitor 9 plugin for Enterprise Connect calls (Phase 0, SDD ADR-15).

| | iOS | Android |
|---|---|---|
| Wake-up push | PushKit VoIP (`<bundle id>.voip`) | FCM high-priority data message |
| System call UI | CallKit (`CXProvider`) | Core-Telecom `CallsManager` + CallStyle full-screen notification |
| Audio | LiveKit Swift SDK, audio session driven by CallKit | LiveKit Android SDK in a `phoneCall` foreground service |
| Credential for call actions | Keychain | Android Keystore (AES-GCM) |

Flow on the callee's phone: push arrives → reported to CallKit / Telecom at once →
the plugin polls `GET /api/v1/calls/{id}` with its device credential so ringing stops
when the caller cancels or the call times out → on Answer it calls
`POST /calls/{id}/accept`, gets the LiveKit token and joins the room natively.

Rules this code keeps (see the Phase 0 plan):
- iOS: every VoIP push is reported to CallKit before any network call; pushes the
  system marks as `mustReport == false` (iOS 26.4+) are not shown.
- Android: the call notification is posted inside `onMessageReceived`, so FCM keeps
  the app's high priority.

`src/` is the TypeScript API; `ios/Sources/EcCallPlugin` and `android/src` hold the
native code. There is no web implementation.
