/** What a CUSTOM user can be given in each section (docs/02-requirements/permissions.md). */

export type Action = 'view' | 'create' | 'edit'

export type PermissionSection = {
  resource: string
  name: string
  help?: string
  actions: readonly Action[]
}

export const actionNames: Record<Action, string> = {
  view: 'مشاهدة',
  create: 'إضافة',
  edit: 'تعديل',
}

const all = ['view', 'create', 'edit'] as const
const viewOnly = ['view'] as const
const voids = 'التعديل يعني الإلغاء والتصحيح'

export const permissionSections: readonly PermissionSection[] = [
  { resource: 'CUSTOMERS', name: 'الزبائن', actions: all },
  {
    resource: 'PRODUCTS',
    name: 'السلع والتصنيفات',
    help: 'التعديل يشمل السعر والصورة والإيقاف',
    actions: all,
  },
  { resource: 'INVOICES', name: 'الفواتير', help: voids, actions: all },
  { resource: 'PAYMENTS', name: 'الدفعات', help: voids, actions: all },
  { resource: 'REPORTS', name: 'التقارير', actions: viewOnly },
  { resource: 'AUDIT_LOGS', name: 'سجل العمليات', actions: viewOnly },
]

/** Creating and editing include viewing, so removing the view removes them too (BR-14). */
export function setPermission(
  permissions: readonly string[],
  resource: string,
  action: Action,
  on: boolean,
): string[] {
  const inSection = (name: string) => name.startsWith(`${resource}:`)
  if (!on)
    return permissions.filter((name) =>
      action === 'view' ? !inSection(name) : name !== `${resource}:${action}`,
    )
  return [...new Set([...permissions, `${resource}:view`, `${resource}:${action}`])]
}

export const countSections = (permissions: readonly string[]) =>
  permissionSections.filter(({ resource }) => permissions.includes(`${resource}:view`)).length
