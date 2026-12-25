import type { ReactNode } from 'react'
import { ForbiddenPage } from '../pages/ForbiddenPage.tsx'
import { usePermission, type Access } from '../permissions.ts'

/** A page for whoever has the permission. The others see why it does not open. */
export function RequireAccess({ access, children }: { access: Access; children: ReactNode }) {
  return usePermission(access) ? children : <ForbiddenPage />
}
