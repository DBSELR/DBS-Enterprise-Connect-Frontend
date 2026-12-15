import {
  IonButton,
  IonContent,
  IonHeader,
  IonInput,
  IonItem,
  IonLabel,
  IonList,
  IonListHeader,
  IonNote,
  IonPage,
  IonTitle,
  IonToolbar,
} from "@ionic/react";
import { EcCall, type CallEvent } from "capacitor-ec-call";
import { useCallback, useEffect, useRef, useState } from "react";

import { api, type CallInfo } from "../lib/api";

function fmt(events: CallEvent[]): string[] {
  return events.map((e, i) => {
    const prev = events[i - 1];
    const delta = prev && prev.callId === e.callId ? ` (+${e.at - prev.at} ms)` : "";
    const time = new Date(e.at).toISOString().slice(11, 23);
    return `${time} ${e.type}${delta}${e.detail ? ` · ${e.detail}` : ""}${e.callId ? ` · ${e.callId.slice(0, 8)}` : ""}`;
  });
}

/** Place a test call and read the native timing log (incoming calls ring natively). */
export function CallPage({ me }: { me: string }) {
  const [email, setEmail] = useState("");
  const [call, setCall] = useState<CallInfo | null>(null);
  const [startedAt, setStartedAt] = useState<number | null>(null);
  const [error, setError] = useState("");
  const [events, setEvents] = useState<CallEvent[]>([]);
  const poll = useRef<number | undefined>(undefined);

  const refreshLog = useCallback(async () => {
    setEvents((await EcCall.getEventLog()).events);
  }, []);

  useEffect(() => {
    void refreshLog();
    const h = EcCall.addListener("callEvent", () => void refreshLog());
    return () => {
      void h.then((x) => x.remove());
    };
  }, [refreshLog]);

  const stopPolling = () => {
    window.clearInterval(poll.current);
    poll.current = undefined;
  };

  async function start() {
    setError("");
    try {
      const peer = await api.lookup(email);
      const conv = await api.openDirect(peer.id);
      const t0 = Date.now();
      const r = await api.startCall(conv.id);
      setStartedAt(t0);
      setCall(r.call);
      await EcCall.joinOutgoingCall({
        callId: r.call.id,
        url: r.livekit.url,
        token: r.livekit.token,
        remoteName: peer.display_name,
      });
      poll.current = window.setInterval(async () => {
        const s = (await api.getCall(r.call.id)).call;
        setCall(s);
        if (s.state === "ended") {
          stopPolling();
          await EcCall.leaveCall({ callId: s.id });
        }
      }, 1500);
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    }
  }

  async function end() {
    if (!call) return;
    try {
      const r = call.state === "ringing" ? await api.cancel(call.id) : await api.hangup(call.id);
      setCall(r.call);
    } finally {
      stopPolling();
      await EcCall.leaveCall({ callId: call.id });
    }
  }

  const live = call && call.state !== "ended";

  return (
    <IonPage>
      <IonHeader>
        <IonToolbar color="primary">
          <IonTitle>Call test · {me}</IonTitle>
        </IonToolbar>
      </IonHeader>
      <IonContent className="ion-padding">
        <IonList>
          <IonItem>
            <IonInput label="Colleague's email" labelPlacement="stacked" type="email" value={email}
              onIonInput={(e) => setEmail(e.detail.value ?? "")} />
          </IonItem>
        </IonList>
        {live ? (
          <IonButton expand="block" color="danger" onClick={end}>
            {call.state === "ringing" ? "Cancel" : "Hang up"}
          </IonButton>
        ) : (
          <IonButton expand="block" disabled={!email} onClick={start}>Call</IonButton>
        )}
        {call && (
          <IonNote>
            Call {call.id.slice(0, 8)}: {call.state}
            {call.end_reason ? ` (${call.end_reason})` : ""}
            {startedAt ? ` · started ${new Date(startedAt).toISOString().slice(11, 23)}` : ""}
          </IonNote>
        )}
        {error && <IonNote color="danger">{error}</IonNote>}

        <IonList>
          <IonListHeader>
            <IonLabel>Native timing log (this phone)</IonLabel>
            <IonButton size="small" onClick={() => navigator.clipboard.writeText(fmt(events).join("\n"))}>
              Copy
            </IonButton>
            <IonButton size="small" onClick={async () => { await EcCall.clearEventLog(); await refreshLog(); }}>
              Clear
            </IonButton>
          </IonListHeader>
          {fmt(events).reverse().map((line, i) => (
            <IonItem key={i} lines="none">
              <IonLabel className="ion-text-wrap" style={{ fontFamily: "monospace", fontSize: 12 }}>
                {line}
              </IonLabel>
            </IonItem>
          ))}
        </IonList>
      </IonContent>
    </IonPage>
  );
}
