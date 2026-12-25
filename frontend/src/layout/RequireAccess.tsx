import type { ReactNode } from 'react'
import { ForbiddenPage } from '../pages/ForbiddenPage.tsx'
import { usePermission, type Access } from '../permissions.ts'

type RequireAccessProps = {
  access: Access
  /** For the others, in place of the page that says why it does not open. */
  otherwise?: ReactNode
  children: ReactNode
}

/** A page for whoever has the permission. The others see why it does not open. */
export function RequireAccess({
  access,
  otherwise = <ForbiddenPage />,
  children,
}: RequireAccessProps) {
  return usePermission(access) ? children : otherwise
}
