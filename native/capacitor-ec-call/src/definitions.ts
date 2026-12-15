import type { PluginListenerHandle } from "@capacitor/core";

export type Platform = "ios" | "android";

export interface PushRegistration {
  platform: Platform;
  /** VoIP push token (iOS PushKit) or FCM registration token (Android). */
  pushToken: string;
  /** iOS only: which APNs environment this build talks to. */
  apnsEnv?: "sandbox" | "production";
}

export interface DeviceCredential {
  /** Backend base URL, e.g. https://poc.example.com */
  apiBaseUrl: string;
  deviceId: string;
  deviceSecret: string;
}

export interface JoinOptions {
  callId: string;
  url: string;
  token: string;
  /** Shown in the system call UI for an outgoing call. */
  remoteName: string;
}

export type CallEventType =
  | "push_received"
  | "ringing_shown"
  | "answered"
  | "accept_ok"
  | "media_connected"
  | "declined"
  | "ended"
  | "error"
  | "log";

export interface CallEvent {
  type: CallEventType;
  callId?: string;
  /** Milliseconds since the Unix epoch, taken on the phone when it happened. */
  at: number;
  detail?: string;
}

export interface PermissionStatus {
  notifications: "granted" | "denied" | "prompt";
  microphone: "granted" | "denied" | "prompt";
  /** Android 14+: can the app show the full-screen incoming-call screen. */
  fullScreenIntent?: "granted" | "denied";
}

export interface EcCallPlugin {
  /** Ask for notification and microphone permission. */
  requestPermissions(): Promise<PermissionStatus>;
  checkPermissions(): Promise<PermissionStatus>;
  /** Android 14+: open the system page where the user allows full-screen call alerts. */
  openFullScreenIntentSettings(): Promise<void>;
  /** Resolves once the platform has issued a push token (PushKit or FCM). */
  getPushRegistration(): Promise<PushRegistration>;
  /** Stored natively (Keychain / Keystore) so calls can be answered while the app is not running. */
  saveDeviceCredential(options: DeviceCredential): Promise<void>;
  clearDeviceCredential(): Promise<void>;
  /** Caller side: join the call's LiveKit room with native audio. */
  joinOutgoingCall(options: JoinOptions): Promise<void>;
  /** Leave the room and end the system call, if any. */
  leaveCall(options: { callId: string }): Promise<void>;
  /** Timing log kept natively, including events from when the app UI was not running. */
  getEventLog(): Promise<{ events: CallEvent[] }>;
  clearEventLog(): Promise<void>;
  addListener(eventName: "callEvent", listener: (event: CallEvent) => void): Promise<PluginListenerHandle>;
  removeAllListeners(): Promise<void>;
}
