import { describe, expect, it } from 'vitest'
import { can, type Access } from './permissions.ts'
import type { CurrentUser } from './session.ts'

const views: Access[] = [
  'CUSTOMERS:view',
  'PRODUCTS:view',
  'INVOICES:view',
  'PAYMENTS:view',
  'REPORTS:view',
  'AUDIT_LOGS:view',
]
const changes: Access[] = [
  'CUSTOMERS:create',
  'CUSTOMERS:edit',
  'PRODUCTS:create',
  'PRODUCTS:edit',
  'INVOICES:create',
  'INVOICES:edit',
  'PAYMENTS:create',
  'PAYMENTS:edit',
]
const all: Access[] = ['ADMIN', ...views, ...changes]

function allowed(role: CurrentUser['role'], permissions: string[] = []) {
  const user = { id: 1, username: 'sara', fullName: 'سارة', mustChangePassword: false }
  return all.filter((access) => can({ ...user, role, permissions }, access))
}

describe('every role against every permission', () => {
  it('gives an ADMIN everything', () => expect(allowed('ADMIN')).toEqual(all))

  it('gives a VIEWER the views, whatever rows are left', () => {
    expect(allowed('VIEWER')).toEqual(views)
    expect(allowed('VIEWER', changes)).toEqual(views)
  })

  it('gives a CUSTOM user only what is chosen, and never what is for ADMIN', () => {
    expect(allowed('CUSTOM')).toEqual([])
    expect(allowed('CUSTOM', [...views, ...changes])).toEqual([...views, ...changes])
    for (const one of [...views, ...changes]) expect(allowed('CUSTOM', [one])).toEqual([one])
  })
})
