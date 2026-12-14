import { APP_NAME } from "@ec/core";

/**
 * Application shell. Routes (login, conversations, calls, meetings, admin) are added
 * phase by phase with their real API integration; none exist yet.
 */
export function App() {
  return (
    <main className="flex min-h-screen items-center justify-center">
      <h1 className="text-3xl font-semibold text-[var(--primary)]">{APP_NAME}</h1>
    </main>
  );
}
