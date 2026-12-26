import type { Access } from './permissions.ts'

export type Section = {
  path: string
  /** The name in the menu and the page title. */
  title: string
  /** Who sees it in the menu and may open it. */
  access: Access
  /** Path of a 24×24 line icon. */
  icon: string
}

export type SectionGroup = { title: string; sections: Section[] }

/** The menu and its routes. To add a section, add one line here. */
// prettier-ignore
export const sectionGroups: SectionGroup[] = [
  { title: 'الديون', sections: [
    { path: '/', title: 'المدينون', access: 'CUSTOMERS:view', icon: 'M4 19V5M4 19h16M8 15v-4M12 15V8M16 15v-6' },
    { path: '/customers', title: 'الزبائن', access: 'CUSTOMERS:view', icon: 'M9 11a3.5 3.5 0 1 0 0-7a3.5 3.5 0 0 0 0 7M2.5 20c.5-3.5 3-5.5 6.5-5.5s6 2 6.5 5.5M16 4.5a3.5 3.5 0 0 1 0 6.2M18 14.8c2 .7 3.2 2.5 3.5 5.2' },
    { path: '/invoices', title: 'الفواتير', access: 'INVOICES:view', icon: 'M8 3h9l3 3v12H8zM8 7H4v14h12v-3M11.5 9.5h5M11.5 13.5h5' },
    { path: '/invoices/new', title: 'فاتورة جديدة', access: 'INVOICES:create', icon: 'M6 3h9l4 4v14H6zM12.5 10v7M9 13.5h7' },
  ] },
  { title: 'المحل', sections: [
    { path: '/products', title: 'السلع', access: 'PRODUCTS:view', icon: 'M8 3h8a1.5 1.5 0 0 1 1.5 1.5v15A1.5 1.5 0 0 1 16 21H8a1.5 1.5 0 0 1-1.5-1.5v-15A1.5 1.5 0 0 1 8 3zM11 18h2' },
    { path: '/categories', title: 'التصنيفات', access: 'PRODUCTS:view', icon: 'M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z' },
  ] },
  { title: 'المتابعة', sections: [
    { path: '/reports', title: 'التقارير', access: 'REPORTS:view', icon: 'M5 20V10M12 20V4M19 20v-7M3 20h18' },
    { path: '/audit-log', title: 'سجل العمليات', access: 'AUDIT_LOGS:view', icon: 'M12 7v5l3.5 2M12 3.5a8.5 8.5 0 1 0 0 17a8.5 8.5 0 0 0 0-17z' },
  ] },
  { title: 'الإدارة', sections: [
    { path: '/users', title: 'المستخدمون', access: 'ADMIN', icon: 'M12 3l7.5 3v5.5c0 4.5-3 7.8-7.5 9.5c-4.5-1.7-7.5-5-7.5-9.5V6zM9 12l2.2 2.2L15.2 10' },
    { path: '/settings', title: 'الإعدادات', access: 'ADMIN', icon: 'M4 7h9M17 7h3M4 17h3M11 17h9M15 4.5v5M9 14.5v5' },
  ] },
]
