# Phase 0 setup: lock-screen calling test

This guide takes the mobile and backend developers from the three repos to two phones
ringing each other while locked. The plan, pass criteria and test matrix are in the
Phase 0 plan document.

## What is in the code

| Repo | Phase 0 parts |
|---|---|
| Backend | `POST /api/v1/devices`, `POST /api/v1/calls`, `GET/POST /api/v1/calls/{id}[/accept,/decline,/cancel,/hangup]`, `GET /api/v1/employees/lookup`; APNs VoIP + FCM sender; 45 s ring timeout (in the relay process) |
| Frontend | `native/capacitor-ec-call` (iOS Swift + Android Kotlin plugin), `apps/mobile` test app (sign in, call, timing log), generated `ios/` and `android/` projects |
| Infra | Push settings passed through Compose |

## 1. Server (backend developer)

Phones on 4G must reach the API and LiveKit over TLS.

1. Point two DNS names at the PoC server, e.g. `poc.<company domain>` (API) and
   `livekit.<company domain>` (LiveKit signalling).
2. Open ports: 443/tcp (nginx), 7881/tcp and 50000-60000/udp (LiveKit media).
3. Put a TLS certificate covering both names in `enterprise-connect-infra/certs/`
   (`fullchain.pem`, `privkey.pem`), e.g. from Let's Encrypt.
4. In `enterprise-connect-infra/.env` set the existing values plus:
   - `POC_API_HOST=poc.<company domain>`, `POC_LIVEKIT_HOST=livekit.<company domain>`
   - `EC_LIVEKIT_URL=wss://livekit.<company domain>`
   - `EC_APNS_KEY_P8` = contents of the `AuthKey_XXXXXXXXXX.p8` file,
     `EC_APNS_KEY_ID`, `EC_APNS_TEAM_ID`, `EC_APNS_BUNDLE_ID=com.dbase.enterpriseconnect`
   - `EC_FCM_SERVICE_ACCOUNT_JSON` = the Firebase service-account JSON on one line
   Never commit this file.
5. Start the stack (`compose.poc.yaml` adds TLS and LiveKit), run migrations, create
   test employees:
   ```
   # in enterprise-connect-backend:
   docker build -f docker/Dockerfile -t enterprise-connect-backend:poc .
   # in enterprise-connect-infra (EC_BACKEND_IMAGE=enterprise-connect-backend:poc in .env):
   export COMPOSE_FILE=compose.yaml:compose.poc.yaml
   docker compose up -d
   docker compose run --rm migrate
   docker compose run --rm -e EC_NEW_PASSWORD='<12+ chars>' api \
     python -m app.cli create-employee --email asha@company --name "Asha"
   ```
6. Check `https://poc.<company domain>/readyz` returns `"status": "ready"`, and the relay
   log has no "APNs not configured" or "FCM not configured" warning.

## 2. Bundle ID

The projects use `com.dbase.enterpriseconnect` (confirmed by SIVA). To change it later, edit `appId` in
`apps/mobile/capacitor.config.ts`, then in Android `applicationId`/`namespace`
(`android/app/build.gradle`) and the package folder, and in Xcode the bundle identifier.
It must be identical in Apple, Firebase and `EC_APNS_BUNDLE_ID`.

## 3. Build the apps (mobile developer)

Needs Node 24, pnpm 10, JDK 21, Android Studio, and a Mac with current Xcode.

```
pnpm install
pnpm --filter @ec/mobile build
cd apps/mobile && npx cap sync
```

### Android
1. In Firebase, add an Android app with the bundle ID; put `google-services.json` in
   `apps/mobile/android/app/`.
2. `cd apps/mobile/android && ./gradlew assembleDebug` (the build adds JitPack for one
   LiveKit library), then install on the test phones, or upload to Play internal testing.
3. First launch: sign in, allow microphone and notifications. On Android 14+, if asked,
   allow "full screen notifications" for the app.
4. Xiaomi, Vivo, Oppo, Realme: also allow Autostart and set battery to "No restrictions".

### iOS
1. Open `apps/mobile/ios/App/App.xcodeproj`. Xcode resolves the Swift packages
   (Capacitor, LiveKit) on first open.
2. Signing & Capabilities: choose the company team, then add **Push Notifications**.
   Background Modes (Voice over IP, Audio, Remote notifications) are already in Info.plist.
3. Build to a phone from Xcode (uses APNs sandbox) or archive to TestFlight (production).
   The app reports which one at registration, so both work with the same server.
4. First launch: sign in and allow the microphone.

**The iOS plugin was written without a Mac and has not been compiled yet.** Expect
small compile fixes in Xcode on first build (most likely around LiveKit API names).
Please send me the errors if any appear.

## 4. Run a test

1. Sign in on phone A and phone B (two different employees, same server).
2. Lock phone B (or swipe the app away for the "killed" scenario).
3. On A, enter B's email and tap Call. A joins the room and waits.
4. B should show the system call screen. Answer, talk, hang up.
5. On each phone open the app, copy the **Native timing log**, and paste it into the
   test sheet. Ring time = B's `ringing_shown` minus A's call start; audio time =
   B's `media_connected` minus `answered`.
6. Repeat for decline, caller cancel, and no answer (rings stop after 45 s).

## Known limits

- The plugin polls call state every 1.5 s to stop ringing on cancel or timeout; Phase 5
  replaces this with the WebSocket.
- iOS 26.4 added a VoIP delegate with `mustReport`; the plugin uses the long-standing
  delegate, which still works, and expired calls are reported then ended at once.
- One call at a time per phone; audio only.
