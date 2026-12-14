# Enterprise Connect – Frontend

pnpm + Turborepo monorepo for the web and mobile clients (SDD §9.1).

```
apps/web        React + TypeScript + Vite + Tailwind v4 + shadcn/ui (React Router, TanStack Query, Zustand)
apps/mobile     Ionic React + Capacitor (iOS and Android)
packages/core   shared framework-free code
packages/api-client, realtime, ui, i18n   planned (see each README)
native/capacitor-ec-call                  native call plugin, Phase 0
```

## Status

Repository structure only (Task 9). Both apps render a themed shell; no screens,
API calls or features exist yet. Native iOS/Android projects are added with
`npx cap add ios|android` in Phase 0.

## Development

Requires Node 22+ and pnpm 10.

```bash
pnpm install
pnpm --filter @ec/web dev       # http://localhost:5173
pnpm --filter @ec/mobile dev    # http://localhost:5174
pnpm typecheck && pnpm test && pnpm build
```

Copy `apps/*/.env.example` to `.env.local` for local settings. Never commit `.env` files
or any secret; the LiveKit API secret never reaches the frontend.
"# DBS-Enterprise-Connect-Frontend" 
