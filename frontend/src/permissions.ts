import { useCurrentUser, type CurrentUser } from './session.ts'

type EditedResource = 'CUSTOMERS' | 'PRODUCTS' | 'INVOICES' | 'PAYMENTS'

export const roleNames: Record<CurrentUser['role'], string> = {
  ADMIN: 'صلاحية كاملة',
  VIEWER: 'مشاهدة فقط',
  CUSTOM: 'صلاحيات مخصصة',
}

/** What an endpoint, a page or a button needs (docs/02-requirements/permissions.md). */
export type Access =
  | 'ADMIN'
  | `${EditedResource | 'REPORTS' | 'AUDIT_LOGS'}:view`
  | `${EditedResource}:${'create' | 'edit'}`

/** The same decision as CurrentUser.can on the server, which checks every request again. */
export function can(user: CurrentUser, access: Access): boolean {
  switch (user.role) {
    case 'ADMIN':
      return true
    case 'VIEWER':
      return access.endsWith(':view')
    case 'CUSTOM':
      return user.permissions.includes(access)
  }
}

/** To hide a button: `const canAdd = usePermission('CUSTOMERS:create')`. */
export const usePermission = (access: Access) => can(useCurrentUser(), access)
