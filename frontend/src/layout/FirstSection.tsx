import { Navigate } from 'react-router'
import { ForbiddenPage } from '../pages/ForbiddenPage.tsx'
import { can } from '../permissions.ts'
import type { SectionGroup } from '../sections.ts'
import { useCurrentUser } from '../session.ts'

/** For whoever may not view the first page: the first section of their menu. */
export function FirstSection({ groups }: { groups: SectionGroup[] }) {
  const user = useCurrentUser()
  const first = groups.flatMap(({ sections }) => sections).find(({ access }) => can(user, access))
  // In place of `/` in the history, and not a redirect of the loader: after the back button that
  // one adds an entry, and `/` stays behind it to redirect again
  return first ? <Navigate to={first.path} replace /> : <ForbiddenPage />
}
