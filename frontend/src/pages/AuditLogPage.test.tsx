import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { AuditEntry } from '../audit-log.ts'
import { APP_ROUTE, type CurrentUser } from '../session.ts'
import { AuditLogPage } from './AuditLogPage.tsx'

const owner = { id: 1, fullName: 'صاحب المحل' }

const price: AuditEntry = {
  id: 12,
  // After midnight in Amman
  createdAt: '2026-12-24T21:05:00Z',
  user: owner,
  action: 'UPDATE',
  entityType: 'PRODUCT',
  entityId: 3,
  subject: { number: null, name: 'شاحن سريع', username: null, invoiceType: null },
  oldValues: { defaultPrice: '23.000' },
  newValues: { defaultPrice: '25.000' },
}
const unknownLogin: AuditEntry = {
  id: 11,
  createdAt: '2026-12-24T06:02:00Z',
  user: null,
  action: 'LOGIN_FAILED',
  entityType: 'USER',
  entityId: null,
  subject: { number: null, name: null, username: null, invoiceType: null },
  oldValues: null,
  newValues: null,
}
const later: AuditEntry = {
  ...price,
  id: 10,
  action: 'MERGE',
  entityType: 'SUPPLIER',
  subject: { number: null, name: null, username: null, invoiceType: null },
  oldValues: null,
  newValues: { points: [{ x: 1 }] },
}

const fetchMock = vi.fn<typeof fetch>()
let answers: { path: string; query: Record<string, string> }[]
let rows: AuditEntry[]
let total: number
let usersAnswer: () => Response

beforeEach(() => {
  answers = []
  rows = [price, unknownLogin, later]
  total = 3
  usersAnswer = () => Response.json([owner, { id: 2, fullName: 'موظف المبيعات' }])
  vi.stubGlobal('fetch', fetchMock)
  fetchMock.mockImplementation(async (input) => {
    const { pathname, searchParams } = new URL(String(input), 'http://shop')
    if (pathname === '/api/audit-logs/users') return usersAnswer()
    const query = Object.fromEntries(searchParams)
    answers.push({ path: pathname, query })
    return Response.json({ items: rows, page: Number(query.page), size: 20, total })
  })
})
afterEach(() => {
  vi.unstubAllGlobals()
  fetchMock.mockReset()
})

function show(role: CurrentUser['role'] = 'ADMIN', permissions: string[] = []) {
  const user = { id: 1, username: 'sara', fullName: 'سارة', mustChangePassword: false }
  const router = createMemoryRouter([
    {
      id: APP_ROUTE,
      path: '/',
      loader: () => ({ ...user, role, permissions }),
      hydrateFallbackElement: <></>,
      element: <AuditLogPage title="سجل العمليات" />,
    },
  ])
  render(<RouterProvider router={router} />)
}
async function open(role?: CurrentUser['role'], permissions?: string[]) {
  show(role, permissions)
  await screen.findByRole('table')
  await screen.findByRole('option', { name: 'موظف المبيعات' })
}

/** What the last request asked for. */
const asked = () => answers.at(-1)?.query
const everything = { q: '', userId: '', action: '', day: '', page: '0' }
const cells = (row: number) =>
  Array.from(screen.getAllByRole('row')[row]!.children, (cell) =>
    cell.textContent.replace(/[\u2068\u2069]/g, '').trim(),
  )
const clear = () => screen.queryByRole('button', { name: 'مسح الفلاتر' })

it('shows who did what, when, and the values before and after', async () => {
  await open()
  expect(cells(0)).toEqual(['الوقت', 'المستخدم', 'العملية', 'على', 'ما تغيّر'])
  expect(cells(1)).toEqual([
    '25/12/2026 00:05',
    'صاحب المحل',
    'تعديل',
    'سلعة: شاحن سريع',
    'السعر: 23.000 صار 25.000',
  ])
  expect(within(screen.getAllByRole('row')[1]!).getByText('23.000').closest('s')).not.toBeNull()
  // Nobody was signed in, and there is nothing to compare
  expect(cells(2)).toEqual(['24/12/2026 09:02', 'غير معروف', 'دخول فاشل', 'حساب غير معروف', ''])
  expect(screen.getByRole('status')).toHaveTextContent('عدد العمليات: 3')
  expect(asked()).toEqual(everything)
})

it('shows what a newer version wrote, as it is stored', async () => {
  await open()
  expect(cells(3).slice(2)).toEqual(['MERGE', 'SUPPLIER: رقم 3', 'points: x: 1'])
})

it('has nothing that changes the log', async () => {
  await open()
  expect(screen.queryAllByRole('button')).toEqual([])
  expect(
    screen.getByText('السجل للقراءة فقط. لا يمكن تعديله أو حذفه من أي حساب.'),
  ).toBeInTheDocument()
  for (const [, init] of fetchMock.mock.calls) expect(init?.method).toBe('GET')
})

it('puts all the filters together, and removes them together', async () => {
  await open()
  await userEvent.type(screen.getByRole('searchbox', { name: 'بحث في السجل' }), 'محمد')
  await waitFor(() => expect(asked()).toEqual({ ...everything, q: 'محمد' }))
  // One request for the whole word
  expect(answers).toHaveLength(2)
  await userEvent.selectOptions(screen.getByLabelText('المستخدم'), 'موظف المبيعات')
  await userEvent.selectOptions(screen.getByLabelText('نوع العملية'), 'تعديل')
  await userEvent.type(screen.getByLabelText('اليوم'), '2026-12-25')
  await waitFor(() =>
    expect(asked()).toEqual({
      q: 'محمد',
      userId: '2',
      action: 'UPDATE',
      day: '2026-12-25',
      page: '0',
    }),
  )

  await userEvent.click(clear()!)
  await waitFor(() => expect(asked()).toEqual(everything))
  expect(clear()).toBeNull()
  expect(screen.getByRole('searchbox')).toHaveFocus()
  expect(screen.getByLabelText('المستخدم')).toHaveValue('')
  expect(screen.getByLabelText('اليوم')).toHaveValue('')
})

it('opens the pages, and goes back to the first with a new filter', async () => {
  Element.prototype.scrollIntoView = vi.fn()
  total = 45
  await open()
  expect(screen.getByRole('status')).toHaveTextContent('من 1 إلى 20، المجموع 45')
  await userEvent.click(screen.getByRole('button', { name: 'التالي' }))
  await waitFor(() => expect(asked()).toEqual({ ...everything, page: '1' }))
  await screen.findByText(/من 21 إلى 40/)
  await userEvent.selectOptions(screen.getByLabelText('نوع العملية'), 'دخول فاشل')
  await waitFor(() => expect(asked()).toEqual({ ...everything, action: 'LOGIN_FAILED' }))
})

it('says so when nothing matches', async () => {
  rows = []
  total = 0
  show()
  expect(await screen.findByText('لا توجد عملية مطابقة.')).toBeInTheDocument()
  expect(screen.getByRole('status')).toHaveTextContent('عدد العمليات: 0')
})

it('offers to load the log and the users again', async () => {
  const works = fetchMock.getMockImplementation()!
  fetchMock.mockRejectedValue(new TypeError('Failed to fetch'))
  show()
  expect(await screen.findByRole('alert')).toHaveTextContent('تعذر الاتصال بالنظام')
  fetchMock.mockImplementation(works)
  await userEvent.click(screen.getByRole('button', { name: 'إعادة المحاولة' }))
  expect(await screen.findByRole('table')).toBeInTheDocument()
  expect(await screen.findByRole('option', { name: 'موظف المبيعات' })).toBeInTheDocument()
})

it('works without the list of the users', async () => {
  usersAnswer = () => new Response(null, { status: 500 })
  show()
  expect(await screen.findByRole('table')).toBeInTheDocument()
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
})

const note = /عمليات الأقسام المسموحة لك فقط/
const sections = ['CUSTOMERS:view', 'PRODUCTS:view', 'INVOICES:view', 'PAYMENTS:view']

it.each([
  ['VIEWER', [], false],
  ['CUSTOM', [...sections, 'AUDIT_LOGS:view'], false],
  ['CUSTOM', [...sections.slice(1), 'AUDIT_LOGS:view'], true],
] as const)('tells %s with %j whether a section is left out', async (role, permissions, told) => {
  await open(role, [...permissions])
  expect(screen.queryAllByText(note)).toHaveLength(told ? 1 : 0)
})
