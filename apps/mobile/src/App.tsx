import { APP_NAME } from "@ec/core";
import { IonApp, IonContent, IonHeader, IonTitle, IonToolbar, setupIonicReact } from "@ionic/react";

import "@ionic/react/css/core.css";
import "./theme.css";

setupIonicReact();

/** Mobile shell. Screens are added phase by phase with real API integration. */
export function App() {
  return (
    <IonApp>
      <IonHeader>
        <IonToolbar color="primary">
          <IonTitle>{APP_NAME}</IonTitle>
        </IonToolbar>
      </IonHeader>
      <IonContent />
    </IonApp>
  );
}
