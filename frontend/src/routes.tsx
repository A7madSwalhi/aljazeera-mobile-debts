import { redirect, type RouteObject } from 'react-router'
import { api } from './api/client.ts'
import { LoadingState } from './components/states.tsx'
import { Layout } from './layout/Layout.tsx'
import { Page } from './layout/Page.tsx'
import { RequireAccess } from './layout/RequireAccess.tsx'
import { RouteError } from './layout/RouteError.tsx'
import { LoginPage } from './pages/LoginPage.tsx'
import { NotFoundPage } from './pages/NotFoundPage.tsx'
import { SetupPage } from './pages/SetupPage.tsx'
import type { SectionGroup } from './sections.ts'
import { APP_ROUTE, loadUser, LOGIN_PATH, loginPathFrom, requestedPage } from './session.ts'

const SETUP_PATH = '/setup'

async function isSetupRequired(signal: AbortSignal) {
  return (await api.get<{ required: boolean }>('/api/setup', signal)).required
}

/** Without a session, every page leads to the login. */
async function openWithUser({ request }: { request: Request }) {
  return (await loadUser(request.signal)) ?? redirect(loginPathFrom(new URL(request.url)))
}

/** Without any account the login leads to the setup, and so does every other page. */
async function openWithoutUser({ request }: { request: Request }) {
  if (await isSetupRequired(request.signal)) return redirect(SETUP_PATH)
  const user = await loadUser(request.signal)
  return user ? redirect(requestedPage(new URL(request.url).search)) : null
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
          id: APP_ROUTE,
          loader: openWithUser,
          // On every navigation: the session may have ended, or an ADMIN may have changed the user
          shouldRevalidate: () => true,
          element: <Layout groups={groups} />,
          children: [
            // Empty pages: each section's own story fills its page
            ...groups
              .flatMap((group) => group.sections)
              .map(({ path, title, access }) => ({
                path,
                element: (
                  <RequireAccess access={access}>
                    <Page title={title} />
                  </RequireAccess>
                ),
              })),
            { path: '*', element: <NotFoundPage /> },
          ],
        },
        {
          path: SETUP_PATH,
          loader: openBeforeSetup,
          element: <SetupPage loginPath={LOGIN_PATH} />,
        },
        { path: LOGIN_PATH, loader: openWithoutUser, element: <LoginPage /> },
      ],
    },
  ]
}
