import { expect, it } from 'vitest'
import { countSections, setPermission } from './user-permissions.ts'

// BR-14
it.each(['create', 'edit'] as const)('%s includes the view', (action) => {
  expect(setPermission([], 'PAYMENTS', action, true)).toEqual([
    'PAYMENTS:view',
    `PAYMENTS:${action}`,
  ])
})

it('removes creating and editing with the view, in that section only', () => {
  const chosen = ['CUSTOMERS:view', 'CUSTOMERS:create', 'PAYMENTS:view', 'PAYMENTS:edit']
  expect(setPermission(chosen, 'PAYMENTS', 'view', false)).toEqual([
    'CUSTOMERS:view',
    'CUSTOMERS:create',
  ])
})

it('keeps the view when creating is removed', () => {
  const chosen = ['CUSTOMERS:view', 'CUSTOMERS:create']
  expect(setPermission(chosen, 'CUSTOMERS', 'create', false)).toEqual(['CUSTOMERS:view'])
})

it('counts sections and not permissions', () => {
  expect(countSections(['CUSTOMERS:view', 'CUSTOMERS:create', 'REPORTS:view'])).toBe(2)
  expect(countSections([])).toBe(0)
})
