import { act, render, screen } from '@testing-library/react'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { clocksDiffer, type Checks } from '../checks.ts'
import { APP_ROUTE, type CurrentUser } from '../session.ts'
import { CheckWarning } from './CheckWarning.tsx'

const fetchMock = vi.fn<typeof fetch>()
const HOUR = 60 * 60 * 1000
let checks: Checks

beforeEach(() => {
  const now = new Date().toISOString()
  checks = {
    books: { checkedAt: '2026-12-27T06:00:00Z', failed: false, differences: [] },
    clock: { now, lastOperationAt: now, behind: false },
  }
  vi.stubGlobal('fetch', fetchMock)
  fetchMock.mockImplementation(async () => Response.json(checks))
})
afterEach(() => {
  vi.unstubAllGlobals()
  fetchMock.mockReset()
})

async function open(role: CurrentUser['role'] = 'ADMIN') {
  const router = createMemoryRouter([
    {
      id: APP_ROUTE,
      path: '*',
      loader: () => ({ role, permissions: [] }),
      element: (
        <>
          <CheckWarning />
          <h1>صفحة</h1>
        </>
      ),
    },
  ])
  render(<RouterProvider router={router} />)
  await screen.findByRole('heading')
  await act(async () => {})
  return router
}

it('says nothing when all is well', async () => {
  await open()
  expect(fetchMock).toHaveBeenCalledOnce()
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
})

it('names what to review, with a way to it', async () => {
  const found = { customerId: 5, customerName: 'محمد العلي' }
  checks.books.differences = [
    { kind: 'INVOICE_ITEMS', count: 12, first: [{ ...found, id: 31, number: 1001 }] },
    { kind: 'PAYMENT_ALLOCATIONS', count: 1, first: [{ ...found, id: 8, number: 1003 }] },
    { kind: 'CUSTOMER_BALANCE', count: 1, first: [{ ...found, id: 5, number: null }] },
  ]
  await open()
  const lines = (await screen.findAllByRole('listitem')).map((line) => line.textContent)
  expect(lines).toEqual([
    'فواتير مجموعها لا يساوي سلعها: 1001، وغيرها 11',
    'دفعات توزيعها على الفواتير لا يساوي مبلغها: R-1003',
    'زبائن رصيدهم لا يساوي فواتيرهم ناقص دفعاتهم: محمد العلي',
  ])
  expect(screen.getByRole('link', { name: '1001' })).toHaveAttribute('href', '/invoices/31')
  expect(screen.getByRole('link', { name: 'R-1003' })).toHaveAttribute('href', '/customers/5')
  expect(screen.getByRole('link', { name: 'محمد العلي' })).toHaveAttribute('href', '/customers/5')
})

it('goes away with the next page once the amounts agree', async () => {
  checks.books.failed = true
  const router = await open()
  expect(await screen.findByRole('alert')).toBeInTheDocument()
  checks.books.failed = false
  await act(() => router.navigate('/customers'))
  await vi.waitFor(() => expect(screen.queryByRole('alert')).not.toBeInTheDocument())
})

it.each([
  ['the check failed', () => ((checks.books.failed = true), Response.json(checks))],
  ['the server failed', () => new Response(null, { status: 500 })],
])('does not look like all is well when %s', async (_, answer) => {
  fetchMock.mockImplementation(async () => answer())
  await open()
  expect(await screen.findByRole('alert')).toHaveTextContent('لم يكتمل فحص الحسابات اليومي')
})

it('says that the clock of the shop is before the last operation', async () => {
  checks.clock = { ...checks.clock, behind: true, lastOperationAt: '2027-01-05T10:00:00Z' }
  await open()
  expect(await screen.findByRole('alert')).toHaveTextContent(
    'وهذا قبل آخر عملية مسجلة (05/01/2027، 13:00). إما أن الساعة متأخرة الآن، أو كانت متقدمة',
  )
})

it.each([-HOUR, HOUR])('blames neither clock when they differ by %d', async (difference) => {
  checks.clock.now = new Date(Date.now() + difference).toISOString()
  await open()
  const warning = await screen.findByRole('alert')
  expect(warning).toHaveTextContent('ساعة جهاز المحل تختلف عن ساعة هذا الجهاز')
  expect(warning).toHaveTextContent('إحدى الساعتين خطأ')
})

const MINUTE = 60 * 1000
it.each([
  ['the same', 0, 0, false],
  ['exactly ten minutes behind', -10 * MINUTE, 0, false],
  ['more than ten minutes behind', -10 * MINUTE - 1, 0, true],
  ['exactly ten minutes ahead', 10 * MINUTE, 0, false],
  ['more than ten minutes ahead', 10 * MINUTE + 1, 0, true],
  ['inside an answer that took an hour', 30 * MINUTE, 60 * MINUTE, false],
])('compares the two clocks: %s', (_, server, answered, differ) => {
  const sent = Date.parse('2026-12-27T10:00:00Z')
  expect(clocksDiffer(new Date(sent + server).toISOString(), sent, sent + answered)).toBe(differ)
})

it.each(['VIEWER', 'CUSTOM'] as const)('asks nothing for %s', async (role) => {
  await open(role)
  expect(fetchMock).not.toHaveBeenCalled()
})

it('leaves a lost connection to the page', async () => {
  fetchMock.mockRejectedValue(new TypeError('Failed to fetch'))
  await open()
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
})
