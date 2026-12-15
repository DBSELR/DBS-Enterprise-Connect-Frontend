import { APP_NAME } from "@ec/core";
import { IonApp, setupIonicReact } from "@ionic/react";
import { useState } from "react";

import "@ionic/react/css/core.css";
import "@ionic/react/css/structure.css";
import "@ionic/react/css/typography.css";
import "./theme.css";
import { CallPage } from "./pages/CallPage";
import { LoginPage } from "./pages/LoginPage";

setupIonicReact();

/**
 * Phase 0 test app: sign in and register for call pushes, then place calls and read
 * the native timing log. Incoming calls ring through CallKit / Android Telecom, not here.
 */
export function App() {
  const [me, setMe] = useState<string | null>(null);
  return (
    <IonApp aria-label={APP_NAME}>
      {me ? <CallPage me={me} /> : <LoginPage onDone={setMe} />}
    </IonApp>
  );
}
