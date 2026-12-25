import type { RouteObject } from 'react-router'
import { ErrorState } from './components/states.tsx'
import { Layout } from './layout/Layout.tsx'
import { Page } from './layout/Page.tsx'
import { ForbiddenPage } from './pages/ForbiddenPage.tsx'
import { NotFoundPage } from './pages/NotFoundPage.tsx'
import type { SectionGroup } from './sections.ts'

export const LOGIN_PATH = '/login'

export function createRoutes(groups: SectionGroup[]): RouteObject[] {
  return [
    {
      errorElement: (
        <ErrorState message="حدث خطأ غير متوقع." onRetry={() => window.location.reload()} />
      ),
      children: [
        {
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
        // Placeholder until S-07
        {
          path: LOGIN_PATH,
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
