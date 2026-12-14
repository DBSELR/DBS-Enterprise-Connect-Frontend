# capacitor-ec-call (not yet created)

Native Capacitor plugin for incoming calls on locked phones (SDD ADR-15):

- iOS: PushKit VoIP push + CallKit, LiveKit Swift SDK; every VoIP push reported to CallKit.
- Android: high-priority FCM + ConnectionService (Core-Telecom), full-screen intent,
  foreground service types phoneCall/microphone/camera, LiveKit Android SDK.

Built and validated in Phase 0 (gate G0) on real devices before calling work starts.
