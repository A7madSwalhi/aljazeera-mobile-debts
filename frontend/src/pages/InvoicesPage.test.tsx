import { act, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { APP_ROUTE, type CurrentUser } from '../session.ts'
import { InvoicesPage } from './InvoicesPage.tsx'

const part = {
  id: 12,
  invoiceNo: 1042,
  type: 'SALE',
  status: 'PARTIALLY_PAID',
  customerId: 5,
  customerName: 'محمد العلي',
  invoiceDate: '2026-12-20',
  totalAmount: '260.000',
  paid: '110.000',
  remaining: '150.000',
  replacementNo: null,
}
const old = { ...part, id: 11, invoiceNo: 1041, type: 'OPENING_BALANCE', status: 'UNPAID' }
const voided = {
  ...part,
  id: 10,
  invoiceNo: 1040,
  status: 'VOIDED',
  paid: null,
  remaining: null,
  replacementNo: 1042,
}

const fetchMock = vi.fn<typeof fetch>()
let asked: Record<string, string>[]
/** What a link waits for, as the real one waits for the session. */
let session: Promise<void> | undefined
let respond: (query: Record<string, string>) => Response | Promise<Response>
const listOf = (items: object[], total = items.length, page = '0') =>
  Response.json({ items, page: Number(page), size: 20, total })

beforeEach(() => {
  asked = []
  session = undefined
  respond = ({ page }) => listOf([part, old, voided], 3, page)
  vi.stubGlobal('fetch', fetchMock)
  // jsdom has no layout
  Element.prototype.scrollIntoView = vi.fn()
  fetchMock.mockImplementation(async (input) => {
    const { pathname, searchParams } = new URL(String(input), 'http://shop')
    expect(pathname).toBe('/api/invoices')
    const query = Object.fromEntries(searchParams)
    asked.push(query)
    return respond(query)
  })
})
afterEach(() => {
  vi.unstubAllGlobals()
  fetchMock.mockReset()
})

async function open(
  address = '/invoices',
  role: CurrentUser['role'] = 'ADMIN',
  can: string[] = [],
) {
  const user = { id: 1, username: 'sara', fullName: 'سارة', mustChangePassword: false }
  const router = createMemoryRouter(
    [
      {
        id: APP_ROUTE,
        loader: async () => {
          await session
          return { ...user, role, permissions: can }
        },
        shouldRevalidate: () => true,
        hydrateFallbackElement: <></>,
        children: [
          { path: '/invoices', element: <InvoicesPage title="الفواتير" /> },
          { path: '/invoices/:id', element: <h1>صفحة الفاتورة</h1> },
          { path: '/customers/:id', element: <h1>صفحة الزبون</h1> },
        ],
      },
    ],
    { initialEntries: [address] },
  )
  render(<RouterProvider router={router} />)
  await screen.findByRole('heading', { level: 1 })
  return router
}

const field = () => screen.getByRole('searchbox', { name: 'بحث' })
const status = () => screen.getByRole('combobox', { name: 'الحالة' })
const period = () => screen.getByRole('combobox', { name: 'الفترة' })
const clear = () => screen.queryByRole('button', { name: 'مسح البحث والفلاتر' })
const cells = (row: number) =>
  Array.from(screen.getAllByRole('row')[row]!.children, (cell) => cell.textContent)

it('shows the invoices, and marks an old debt and a voided one', async () => {
  await open()
  await screen.findByRole('table')
  expect(asked).toEqual([{ page: '0' }])
  expect(cells(0)).toEqual([
    'الرقم',
    'التاريخ',
    'الزبون',
    'المجموع (د.أ)',
    'المدفوع (د.أ)',
    'المتبقي (د.أ)',
    'الحالة',
  ])
  expect(cells(1)).toEqual([
    '1042',
    '20/12/2026',
    'محمد العلي',
    '260.000',
    '110.000',
    '150.000',
    'مدفوعة جزئيًا',
  ])
  expect(cells(2)[0]).toBe('1041دين قديم')
  expect(cells(2)[6]).toBe('غير مدفوع')
  expect(cells(3).slice(3)).toEqual(['260.000', '0.000', 'لا يُحسب', 'ملغاةبديلتها 1042'])
  expect(screen.getByRole('link', { name: '1040' })).toHaveClass('line-through')
  expect(screen.getByRole('link', { name: '1041' })).not.toHaveClass('line-through')
  expect(screen.getByRole('link', { name: '1042' })).toHaveAttribute('href', '/invoices/12')
  expect(screen.getByRole('status')).toHaveTextContent('عدد النتائج: 3، صفحة 1 من 1')
  expect(screen.getByRole('button', { name: 'السابق' })).toBeDisabled()
  expect(screen.getByRole('button', { name: 'التالي' })).toBeDisabled()
  for (const customer of screen.getAllByRole('link', { name: 'محمد العلي' }))
    expect(customer).toHaveAttribute('href', '/customers/5')
  expect(clear()).not.toBeInTheDocument()
})

it('opens the invoice that is pressed right after typing', async () => {
  const router = await open()
  await screen.findByRole('table')
  let answer = () => {}
  session = new Promise((resolve) => (answer = resolve))
  await userEvent.type(field(), '1042')
  await userEvent.click(screen.getByRole('link', { name: '1042' }))
  // Longer than the wait after the last key
  await act(() => new Promise((resolve) => setTimeout(resolve, 400)))
  answer()
  expect(await screen.findByRole('heading', { name: 'صفحة الفاتورة' })).toBeVisible()
  expect(router.state.location.pathname).toBe('/invoices/12')
})

it('asks once after typing, and keeps the search in the address', async () => {
  const router = await open()
  await screen.findByRole('table')
  await userEvent.type(field(), '1,250.5')
  await waitFor(() => expect(router.state.location.search).toBe('?q=1%2C250.5'))
  await waitFor(() => expect(asked).toEqual([{ page: '0' }, { q: '1,250.5', page: '0' }]))
  await userEvent.selectOptions(status(), 'مسددة')
  await waitFor(() => expect(asked.at(-1)).toEqual({ q: '1,250.5', status: 'PAID', page: '0' }))
  expect(field()).toHaveValue('1,250.5')

  await userEvent.click(clear()!)
  await waitFor(() => expect(asked.at(-1)).toEqual({ page: '0' }))
  expect(router.state.location.search).toBe('')
  expect(field()).toHaveValue('')
  expect(field()).toHaveFocus()
})

it.each([
  ['an invoice', '1042', 'صفحة الفاتورة'],
  ['a customer', 'محمد العلي', 'صفحة الزبون'],
])('comes back from %s to the same search, filters and page', async (_, link, opened) => {
  respond = ({ page }) => listOf([part], 45, page)
  const router = await open(
    '/invoices?q=محمد&status=PARTIALLY_PAID&period=BETWEEN&from=2026-11-01&to=2026-12-01',
  )
  await userEvent.click(await screen.findByRole('button', { name: 'التالي' }))
  const query = {
    q: 'محمد',
    status: 'PARTIALLY_PAID',
    period: 'BETWEEN',
    from: '2026-11-01',
    to: '2026-12-01',
    page: '1',
  }
  await waitFor(() => expect(asked.at(-1)).toEqual(query))
  await screen.findByText('عدد النتائج: 45، صفحة 2 من 3')

  await userEvent.click(screen.getByRole('link', { name: link }))
  await screen.findByRole('heading', { name: opened })
  const before = asked.length
  await act(() => router.navigate(-1))
  await screen.findByText('عدد النتائج: 45، صفحة 2 من 3')
  expect(asked.slice(before)).toEqual([query])
  expect(field()).toHaveValue('محمد')
  expect(status()).toHaveValue('PARTIALLY_PAID')
  expect(screen.getByLabelText('من')).toHaveValue('2026-11-01')
})

it('starts a new search from the first page', async () => {
  respond = ({ page }) => listOf([part], 45, page)
  await open('/invoices?page=2')
  await screen.findByText('عدد النتائج: 45، صفحة 2 من 3')
  await userEvent.type(field(), 'س')
  await waitFor(() => expect(asked.at(-1)).toEqual({ q: 'س', page: '0' }))
})

it('empties the fields when the menu opens the plain list, also while typing', async () => {
  const router = await open('/invoices?q=سارة')
  await screen.findByRole('table')
  await userEvent.type(field(), ' حداد')
  await act(() => router.navigate('/invoices'))
  expect(field()).toHaveValue('')
  await waitFor(() => expect(asked.at(-1)).toEqual({ page: '0' }))
  // Longer than the delay of the last letter
  await act(() => new Promise((done) => setTimeout(done, 400)))
  expect(router.state.location.search).toBe('')
  expect(asked.at(-1)).toEqual({ page: '0' })
})

it('does not let an old answer replace a newer one', async () => {
  const waiting: Record<string, (answer: Response) => void> = {}
  respond = ({ q = '' }) => new Promise((done) => (waiting[q] = done))
  await open('/invoices?q=1')
  await waitFor(() => expect(waiting['1']).toBeDefined())
  await userEvent.type(field(), '0')
  await waitFor(() => expect(waiting['10']).toBeDefined())
  await act(async () => waiting['10']!(listOf([{ ...part, invoiceNo: 10 }])))
  await screen.findByRole('link', { name: '10' })
  await act(async () => waiting['1']!(listOf([{ ...part, invoiceNo: 1 }])))
  expect(screen.getByRole('link', { name: '10' })).toBeInTheDocument()
  expect(screen.queryByRole('link', { name: '1' })).not.toBeInTheDocument()
})

it('keeps the letters typed while the address is changing', async () => {
  await open()
  await screen.findByRole('table')
  await userEvent.type(field(), 'مح')
  await waitFor(() => expect(asked.at(-1)?.q).toBe('مح'))
  await userEvent.type(field(), 'مد')
  expect(field()).toHaveValue('محمد')
  await waitFor(() => expect(asked.at(-1)?.q).toBe('محمد'))
  expect(field()).toHaveValue('محمد')
})

it('says that nothing is there, or that nothing matches', async () => {
  respond = () => listOf([])
  await open()
  expect(await screen.findByText('لا توجد فواتير بعد.')).toBeInTheDocument()
  await userEvent.type(field(), 'zz')
  expect(
    await screen.findByText('لا توجد فاتورة مطابقة. جرّب رقمًا أو اسمًا آخر، أو امسح الفلاتر.'),
  ).toBeInTheDocument()
  expect(screen.getByText('عدد النتائج: 0، صفحة 1 من 1')).toBeInTheDocument()
})

it('leads out of a page after the last one', async () => {
  respond = ({ page }) => listOf(page === '0' ? [part] : [], 1, page)
  await open('/invoices?page=9')
  await userEvent.click(await screen.findByRole('button', { name: 'الصفحة الأولى' }))
  expect(await screen.findByRole('link', { name: '1042' })).toBeInTheDocument()
})

it('shows the reason of a failure and tries again', async () => {
  respond = () => Response.json({}, { status: 500 })
  await open()
  expect(await screen.findByRole('alert')).toHaveTextContent('حدث خطأ في النظام')
  respond = () => listOf([part])
  await userEvent.click(screen.getByRole('button', { name: 'إعادة المحاولة' }))
  expect(await screen.findByRole('link', { name: '1042' })).toBeInTheDocument()
})

it('shows the error of the period at its field', async () => {
  const message = 'اختر تاريخ بداية قبل تاريخ النهاية'
  respond = () =>
    Response.json(
      { code: 'VALIDATION_FAILED', detail: 'راجع الحقول.', errors: { from: message } },
      { status: 422 },
    )
  await open('/invoices?period=BETWEEN&from=2026-12-02&to=2026-12-01')
  await waitFor(() => expect(screen.getByLabelText('من')).toHaveAccessibleDescription(message))
  expect(screen.queryByRole('button', { name: 'إعادة المحاولة' })).not.toBeInTheDocument()
})

it('offers the phone only to a user who may see customers', async () => {
  await open('/invoices', 'CUSTOM', ['INVOICES:view'])
  await screen.findByRole('table')
  expect(field()).toHaveAttribute('placeholder', 'رقم الفاتورة أو اسم الزبون أو المبلغ')
  expect(screen.queryByRole('link', { name: 'فاتورة جديدة' })).not.toBeInTheDocument()
  expect(screen.getAllByText('محمد العلي')).toHaveLength(3)
  expect(screen.queryByRole('link', { name: 'محمد العلي' })).not.toBeInTheDocument()
})

it('says to the others that a phone also works', async () => {
  await open('/invoices', 'VIEWER')
  await screen.findByRole('table')
  expect(field()).toHaveAttribute('placeholder', 'رقم الفاتورة أو اسم الزبون أو هاتفه أو المبلغ')
})

it('leads to a new invoice for whoever may create one', async () => {
  await open('/invoices', 'CUSTOM', ['INVOICES:view', 'INVOICES:create'])
  expect(screen.getByRole('link', { name: 'فاتورة جديدة' })).toHaveAttribute(
    'href',
    '/invoices/new',
  )
})

it('has the days only between two of them, from the first of this month', async () => {
  vi.useFakeTimers({ toFake: ['Date'], now: new Date('2026-11-30T22:30:00Z') })
  try {
    const router = await open()
    await screen.findByRole('table')
    expect(screen.queryByLabelText('من')).not.toBeInTheDocument()
    await userEvent.selectOptions(period(), 'هذا الشهر')
    await waitFor(() => expect(asked.at(-1)).toEqual({ period: 'MONTH', page: '0' }))
    expect(screen.queryByLabelText('من')).not.toBeInTheDocument()

    await userEvent.selectOptions(period(), 'بين تاريخين')
    // It is already December in Amman
    const days = { period: 'BETWEEN', from: '2026-12-01', to: '2026-12-01' }
    await waitFor(() => expect(asked.at(-1)).toEqual({ ...days, page: '0' }))
    expect(Object.fromEntries(new URLSearchParams(router.state.location.search))).toEqual(days)
    expect(screen.getByLabelText('إلى')).toHaveValue('2026-12-01')

    await userEvent.selectOptions(period(), 'كل الفترات')
    await waitFor(() => expect(asked.at(-1)).toEqual({ page: '0' }))
    expect(router.state.location.search).toBe('')
  } finally {
    vi.useRealTimers()
  }
})
