import { redirect, type RouteObject } from 'react-router'
import { api } from './api/client.ts'
import { LoadingState } from './components/states.tsx'
import { Layout } from './layout/Layout.tsx'
import { Page } from './layout/Page.tsx'
import { RouteError } from './layout/RouteError.tsx'
import { ForbiddenPage } from './pages/ForbiddenPage.tsx'
import { NotFoundPage } from './pages/NotFoundPage.tsx'
import { SetupPage } from './pages/SetupPage.tsx'
import type { SectionGroup } from './sections.ts'

export const LOGIN_PATH = '/login'
const SETUP_PATH = '/setup'

async function isSetupRequired(signal: AbortSignal) {
  return (await api.get<{ required: boolean }>('/api/setup', signal)).required
}

/** Without any account, every address leads to the setup. */
async function openAfterSetup({ request }: { request: Request }) {
  return (await isSetupRequired(request.signal)) ? redirect(SETUP_PATH) : null
}

/** With an account, the setup is closed for good. */
async function openBeforeSetup({ request }: { request: Request }) {
  return (await isSetupRequired(request.signal)) ? null : redirect(LOGIN_PATH)
}

export function createRoutes(groups: SectionGroup[]): RouteObject[] {
  return [
    {
      errorElement: <RouteError />,
      hydrateFallbackElement: <LoadingState />,
      children: [
        {
          loader: openAfterSetup,
          // Asked once: an account is never deleted, so the answer cannot change back
          shouldRevalidate: () => false,
          element: <Layout groups={groups} />,
          children: [
            // Empty pages: each section's own story fills its page
            ...groups
              .flatMap((group) => group.sections)
              .map(({ path, title }) => ({ path, element: <Page title={title} /> })),
            // S-10 shows this page in place of a section that the user may not open
            { path: '/forbidden', element: <ForbiddenPage /> },
            { path: '*', element: <NotFoundPage /> },
          ],
        },
        {
          path: SETUP_PATH,
          loader: openBeforeSetup,
          element: <SetupPage loginPath={LOGIN_PATH} />,
        },
        // Placeholder until S-07
        {
          path: LOGIN_PATH,
          loader: openAfterSetup,
          element: (
            <main className="p-8">
              <Page title="تسجيل الدخول" />
            </main>
          ),
        },
      ],
    },
  ]
}
