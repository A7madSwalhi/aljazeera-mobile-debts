import type { ComponentType } from 'react'
import { redirect, type RouteObject } from 'react-router'
import { api } from './api/client.ts'
import { LoadingState } from './components/states.tsx'
import { FirstSection } from './layout/FirstSection.tsx'
import { Layout } from './layout/Layout.tsx'
import { Page } from './layout/Page.tsx'
import { RequireAccess } from './layout/RequireAccess.tsx'
import { RouteError } from './layout/RouteError.tsx'
import { AuditLogPage } from './pages/AuditLogPage.tsx'
import { CategoriesPage } from './pages/CategoriesPage.tsx'
import { ChangePasswordPage } from './pages/ChangePasswordPage.tsx'
import { CorrectInvoicePage } from './pages/CorrectInvoicePage.tsx'
import { CustomerPage } from './pages/CustomerPage.tsx'
import { CustomersPage } from './pages/CustomersPage.tsx'
import { DebtorsPage } from './pages/DebtorsPage.tsx'
import { InvoiceDraftsPage } from './pages/InvoiceDraftsPage.tsx'
import { InvoicePage } from './pages/InvoicePage.tsx'
import { InvoicesPage } from './pages/InvoicesPage.tsx'
import { LoginPage } from './pages/LoginPage.tsx'
import { NewInvoicePage } from './pages/NewInvoicePage.tsx'
import { NewPaymentPage } from './pages/NewPaymentPage.tsx'
import { NotFoundPage } from './pages/NotFoundPage.tsx'
import { ProductsPage } from './pages/ProductsPage.tsx'
import { ReportsPage } from './pages/ReportsPage.tsx'
import { SettingsPage } from './pages/SettingsPage.tsx'
import { SetupPage } from './pages/SetupPage.tsx'
import { UsersPage } from './pages/UsersPage.tsx'
import type { SectionGroup } from './sections.ts'
import {
  APP_ROUTE,
  loadUser,
  LOGIN_PATH,
  loginPathFrom,
  PASSWORD_PATH,
  passwordPathFrom,
  requestedPage,
} from './session.ts'

const SETUP_PATH = '/setup'

/** The pages built so far. The other sections stay empty until their own story. */
const pages: Record<string, ComponentType<{ title: string }>> = {
  '/': DebtorsPage,
  '/customers': CustomersPage,
  '/invoices/new': NewInvoicePage,
  '/invoices': InvoicesPage,
  '/categories': CategoriesPage,
  '/products': ProductsPage,
  '/reports': ReportsPage,
  '/audit-log': AuditLogPage,
  '/users': UsersPage,
  '/settings': SettingsPage,
}

async function isSetupRequired(signal: AbortSignal) {
  return (await api.get<{ required: boolean }>('/api/setup', signal)).required
}

/** Without a session every page leads to the login, and with a temporary password to its change. */
async function openWithUser({ request }: { request: Request }) {
  const user = await loadUser(request.signal)
  if (!user) return redirect(loginPathFrom(new URL(request.url)))
  return user.mustChangePassword ? redirect(passwordPathFrom(new URL(request.url))) : user
}

/** Open to every user, a temporary password or not. */
async function openPassword({ request }: { request: Request }) {
  return (await loadUser(request.signal)) ?? redirect(loginPathFrom(new URL(request.url)))
}

/** Without any account the login leads to the setup, and so does every other page. */
async function openWithoutUser({ request }: { request: Request }) {
  // First, because the server answers nothing else to a user with a temporary password
  if (await loadUser(request.signal)) return redirect(requestedPage(new URL(request.url).search))
  return (await isSetupRequired(request.signal)) ? redirect(SETUP_PATH) : null
}

/** With an account, the setup is closed for good. */
async function openBeforeSetup({ request }: { request: Request }) {
  if (await loadUser(request.signal)) return redirect('/')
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
            ...groups
              .flatMap((group) => group.sections)
              .map(({ path, title, access }) => {
                const Content = pages[path] ?? Page
                return {
                  path,
                  element: (
                    <RequireAccess
                      access={access}
                      otherwise={path === '/' ? <FirstSection groups={groups} /> : undefined}
                    >
                      <Content title={title} />
                    </RequireAccess>
                  ),
                }
              }),
            {
              path: '/customers/:id',
              element: (
                <RequireAccess access="CUSTOMERS:view">
                  <CustomerPage />
                </RequireAccess>
              ),
            },
            {
              path: '/invoices/drafts',
              element: (
                <RequireAccess access="INVOICES:create">
                  <InvoiceDraftsPage />
                </RequireAccess>
              ),
            },
            {
              path: '/invoices/:id',
              element: (
                <RequireAccess access="INVOICES:view">
                  <InvoicePage />
                </RequireAccess>
              ),
            },
            {
              path: '/invoices/:id/correct',
              element: (
                <RequireAccess access="INVOICES:edit">
                  <CorrectInvoicePage />
                </RequireAccess>
              ),
            },
            {
              path: '/payments/new',
              element: (
                <RequireAccess access="PAYMENTS:create">
                  <NewPaymentPage />
                </RequireAccess>
              ),
            },
            { path: '*', element: <NotFoundPage /> },
          ],
        },
        {
          path: SETUP_PATH,
          loader: openBeforeSetup,
          element: <SetupPage loginPath={LOGIN_PATH} />,
        },
        { path: PASSWORD_PATH, loader: openPassword, element: <ChangePasswordPage /> },
        { path: LOGIN_PATH, loader: openWithoutUser, element: <LoginPage /> },
      ],
    },
  ]
}
