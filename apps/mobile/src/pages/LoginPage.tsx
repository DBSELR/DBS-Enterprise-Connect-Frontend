import {
  IonButton,
  IonContent,
  IonHeader,
  IonInput,
  IonItem,
  IonList,
  IonNote,
  IonPage,
  IonSpinner,
  IonTitle,
  IonToolbar,
} from "@ionic/react";
import { EcCall } from "capacitor-ec-call";
import { useState } from "react";

import { api, session } from "../lib/api";

const withTimeout = <T,>(p: Promise<T>, ms: number, what: string) =>
  Promise.race([
    p,
    new Promise<never>((_, reject) => setTimeout(() => reject(new Error(`${what} timed out`)), ms)),
  ]);

/** Sign in, then register this phone for call pushes. */
export function LoginPage({ onDone }: { onDone: (email: string) => void }) {
  const [baseUrl, setBaseUrl] = useState(session.baseUrl);
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [status, setStatus] = useState<string>("");
  const [busy, setBusy] = useState(false);

  async function submit() {
    setBusy(true);
    try {
      session.baseUrl = baseUrl;
      setStatus("Signing in…");
      const t = await api.login(email, password);
      session.token = t.access_token;

      setStatus("Asking for microphone and notification permission…");
      const perms = await EcCall.requestPermissions();
      if (perms.microphone !== "granted") throw new Error("Microphone permission is needed for calls");
      if (perms.fullScreenIntent === "denied") {
        setStatus("Allow full-screen call alerts, then come back and sign in again.");
        await EcCall.openFullScreenIntentSettings();
        return;
      }

      setStatus("Waiting for the push token…");
      const reg = await withTimeout(EcCall.getPushRegistration(), 20000, "Push registration");
      const dev = await api.registerDevice({
        platform: reg.platform,
        push_token: reg.pushToken,
        apns_env: reg.apnsEnv,
        app_version: "phase0",
      });
      await EcCall.saveDeviceCredential({
        apiBaseUrl: session.baseUrl,
        deviceId: dev.device_id,
        deviceSecret: dev.device_secret,
      });
      setStatus("");
      onDone(email);
    } catch (e) {
      setStatus(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(false);
    }
  }

  return (
    <IonPage>
      <IonHeader>
        <IonToolbar color="primary">
          <IonTitle>Sign in</IonTitle>
        </IonToolbar>
      </IonHeader>
      <IonContent className="ion-padding">
        <IonList>
          <IonItem>
            <IonInput label="Server" labelPlacement="stacked" type="url" value={baseUrl}
              placeholder="https://poc.example.com" onIonInput={(e) => setBaseUrl(e.detail.value ?? "")} />
          </IonItem>
          <IonItem>
            <IonInput label="Email" labelPlacement="stacked" type="email" value={email}
              autocomplete="email" onIonInput={(e) => setEmail(e.detail.value ?? "")} />
          </IonItem>
          <IonItem>
            <IonInput label="Password" labelPlacement="stacked" type="password" value={password}
              onIonInput={(e) => setPassword(e.detail.value ?? "")} />
          </IonItem>
        </IonList>
        <IonButton expand="block" disabled={busy || !baseUrl || !email || !password} onClick={submit}>
          {busy ? <IonSpinner name="dots" /> : "Sign in and register this phone"}
        </IonButton>
        {status && <IonNote color="medium">{status}</IonNote>}
      </IonContent>
    </IonPage>
  );
}
