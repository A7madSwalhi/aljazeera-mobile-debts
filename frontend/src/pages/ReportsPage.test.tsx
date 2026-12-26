import { act, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { APP_ROUTE, type CurrentUser } from '../session.ts'
import { ReportsPage } from './ReportsPage.tsx'

// As in design/screens/desktop/Reports.png and design/screens/states/report-*.png
const customers = {
  totals: { totalAmount: '992.750', paid: '325.000', remaining: '667.750' },
  items: [
    {
      id: 3,
      fullName: 'خالد النمر',
      invoiceCount: 1,
      totalAmount: '360.000',
      paid: '40.000',
      remaining: '320.000',
      lastPayment: '2026-11-02',
      late: true,
    },
    {
      id: 4,
      fullName: 'رنا عودة',
      invoiceCount: 0,
      totalAmount: '70.000',
      paid: '0.000',
      remaining: '70.000',
      lastPayment: null,
      late: false,
    },
  ],
}
const invoices = {
  totals: {
    invoiceCount: 1,
    totalAmount: '130.000',
    discount: '4.000',
    paid: '50.000',
    remaining: '80.000',
  },
  items: [
    {
      id: 36,
      invoiceNo: 1036,
      type: 'SALE',
      invoiceDate: '2026-11-15',
      customerId: 5,
      customerName: 'محمد العلي',
      discount: '4.000',
      totalAmount: '90.000',
      paid: '50.000',
      remaining: '40.000',
    },
    {
      id: 12,
      invoiceNo: 1012,
      type: 'OPENING_BALANCE',
      invoiceDate: '2025-01-01',
      customerId: 5,
      customerName: 'محمد العلي',
      discount: '0.000',
      totalAmount: '40.000',
      paid: '0.000',
      remaining: '40.000',
    },
  ],
}
const collection = {
  totals: { amount: '70.000', cash: '70.000', cliq: '0.000', other: '0.000' },
  items: [
    {
      id: 94,
      receiptNo: 2094,
      paidAt: '2026-12-25',
      customerId: 5,
      customerName: 'محمد العلي',
      invoices: [
        { id: 12, invoiceNo: 1012, type: 'OPENING_BALANCE' },
        { id: 36, invoiceNo: 1036, type: 'SALE' },
      ],
      method: 'CASH',
      amount: '70.000',
    },
  ],
}
const ageing = {
  totals: { upTo30: '237.750', from31To60: '110.000', over60: '320.000', remaining: '667.750' },
  items: [
    {
      id: 5,
      fullName: 'محمد العلي',
      upTo30: '110.000',
      from31To60: '40.000',
      over60: '0.000',
      remaining: '150.000',
      late: false,
    },
    {
      id: 4,
      fullName: 'رنا عودة',
      upTo30: '0.000',
      from31To60: '70.000',
      over60: '0.000',
      remaining: '70.000',
      late: true,
    },
  ],
}
const paidPart = { id: 94, receiptNo: 2094, method: 'CASH', paidAt: '2026-12-25' }
const details = {
  totals: invoices.totals,
  items: [
    {
      invoice: invoices.items[0],
      items: [
        {
          id: 1,
          description: 'شاحن سريع',
          quantity: 2,
          unitPrice: '23.000',
          lineTotal: '46.000',
        },
        {
          id: 2,
          description: 'سماعات سلكية',
          quantity: 1,
          unitPrice: '44.000',
          lineTotal: '44.000',
        },
      ],
      payments: [{ ...paidPart, amount: '50.000' }],
    },
    { invoice: invoices.items[1], items: [], payments: [{ ...paidPart, amount: '20.000' }] },
  ] as object[],
}
const mohammad = { id: 5, fullName: 'محمد العلي', phone: '0790000101' }
const admin: CurrentUser = {
  id: 1,
  username: 'owner',
  fullName: 'صاحب المحل',
  role: 'ADMIN',
  mustChangePassword: false,
  permissions: [],
}
const custom = (...permissions: string[]): CurrentUser => ({
  ...admin,
  role: 'CUSTOM',
  permissions,
})

const fetchMock = vi.fn<typeof fetch>()
const scrollIntoView = vi.fn()
/** What a link waits for, as the real one waits for the session. */
let session: Promise<void> | undefined
/** The reports that were asked for, after /api/reports/. */
let asked: string[]
let total: number | null
let refusal: Response | null

beforeEach(() => {
  asked = []
  session = undefined
  total = null
  refusal = null
  Element.prototype.scrollIntoView = scrollIntoView
  vi.stubGlobal('fetch', fetchMock)
  fetchMock.mockImplementation(async (input) => {
    const { pathname, search, searchParams } = new URL(String(input), 'http://shop')
    if (pathname === '/api/customers') return Response.json({ items: [mohammad], total: 1 })
    const type = pathname.replace('/api/reports/', '')
    asked.push(type + search)
    if (refusal) return refusal.clone()
    const report = { customers, invoices, collection, ageing, 'customer-details': details }[type]!
    const page = Number(searchParams.get('page'))
    const isAfterLast = total !== null && page * 20 >= total
    return Response.json({
      ...report,
      filters: [`كلمات ${type}`, 'المتبقي أكثر من 100 د.أ'],
      customer: searchParams.has('customerId') ? mohammad : null,
      items: total === 0 || isAfterLast ? [] : report.items,
      page,
      size: 20,
      total: total ?? report.items.length,
    })
  })
})
afterEach(() => {
  vi.unstubAllGlobals()
  fetchMock.mockReset()
  scrollIntoView.mockReset()
})

function open(search = '', user = admin) {
  const router = createMemoryRouter(
    [
      {
        id: APP_ROUTE,
        loader: async () => {
          await session
          return user
        },
        shouldRevalidate: () => true,
        children: [
          { path: '/reports', element: <ReportsPage title="التقارير" /> },
          { path: '/invoices/:id', element: <p>الفاتورة نفسها</p> },
        ],
      },
    ],
    { initialEntries: [`/reports${search}`] },
  )
  render(<RouterProvider router={router} />)
  return router
}
type Router = ReturnType<typeof open>
const address = (router: Router) => router.state.location.search
const cells = async (name: RegExp) =>
  within(await screen.findByRole('row', { name }))
    .getAllByRole('cell')
    .map((cell) => cell.textContent)
const rowsOf = (table: HTMLElement) =>
  within(table)
    .getAllByRole('row')
    .slice(1)
    .map((row) => [...row.children].map((cell) => cell.textContent).join(' '))
const totals = () =>
  screen
    .getAllByRole('definition')
    .map((amount) => `${amount.previousSibling?.textContent} ${amount.textContent}`)
const tab = (name: string) => screen.getByRole('button', { name })
const field = (name: string) => screen.getByLabelText<HTMLInputElement>(name)
const labels = () => [...document.querySelectorAll('label')].map((label) => label.textContent)

it('opens the invoice that is pressed right after typing', async () => {
  const router = open('?report=invoices')
  const invoice = await screen.findByRole('link', { name: /1036/ })
  let answer = () => {}
  session = new Promise((resolve) => (answer = resolve))
  await userEvent.type(field('المبلغ أكثر من (د.أ)'), '7')
  await userEvent.click(invoice)
  // Longer than the wait after the last key
  await act(() => new Promise((resolve) => setTimeout(resolve, 500)))
  answer()
  expect(await screen.findByText('الفاتورة نفسها')).toBeVisible()
  expect(router.state.location.pathname).toBe('/invoices/36')
})

it('shows the customers first, with the totals of the server', async () => {
  const router = open()
  expect(await cells(/خالد/)).toEqual(['1', '360.000', '40.000', '320.000', '02/11/2026', 'متأخر'])
  expect(await cells(/رنا/)).toEqual(['0', '70.000', '0.000', '70.000', 'لم يدفع', ''])
  expect(totals()).toEqual([
    'عدد الزبائن 2',
    'مجموع الفواتير 992.750',
    'المدفوع 325.000',
    'المتبقي 667.750',
  ])
  expect(labels()).toEqual([
    'الفترة',
    'عدد الفواتير أكثر من',
    'المبلغ أكثر من (د.أ)',
    'المبلغ يُقاس على',
    'الحالة',
  ])
  expect(screen.getByRole('status')).toHaveTextContent(
    'يعرض التقرير: كلمات customers، المتبقي أكثر من 100 د.أ',
  )
  expect(asked).toEqual(['customers?page=0'])
  expect(address(router)).toBe('')
  expect(screen.getAllByRole('link').map((link) => link.textContent)).toEqual([
    'خالد النمر',
    'رنا عودة',
  ])
  expect(screen.getAllByRole('button').map((button) => button.textContent)).toEqual([
    'تنزيل PDF للطباعة',
    'الزبائن',
    'الفواتير',
    'التحصيل',
    'أعمار الديون',
    'تفاصيل زبون',
  ])
})

it('shows the invoices, with the old debts apart from their number', async () => {
  open()
  await userEvent.click(await screen.findByRole('button', { name: 'الفواتير' }))
  expect(await screen.findByRole('link', { name: 'فاتورة 1036' })).toHaveAttribute(
    'href',
    '/invoices/36',
  )
  expect(screen.getByRole('link', { name: '1012 دين قديم' })).toHaveAttribute(
    'href',
    '/invoices/12',
  )
  expect((await cells(/1036/)).slice(1)).toEqual([
    '15/11/2026',
    '4.000',
    '90.000',
    '50.000',
    '40.000',
  ])
  expect(totals()).toEqual([
    'عدد الفواتير 1',
    'ديون قديمة 1',
    'المجموع 130.000',
    'الخصم 4.000',
    'المدفوع 50.000',
    'المتبقي 80.000',
  ])
  expect(tab('الفواتير')).toHaveAttribute('aria-pressed', 'true')
  expect(tab('الزبائن')).toHaveAttribute('aria-pressed', 'false')
})

it('shows a payment once with all its invoices', async () => {
  open('?report=collection')
  expect(await cells(/R-2094/)).toEqual([
    'R-2094',
    '25/12/2026',
    '1012 دين قديم1036',
    'نقدًا',
    '70.000',
  ])
  expect(totals()).toEqual(['مجموع التحصيل 70.000', 'نقدًا 70.000', 'كليك 0.000', 'عدد الدفعات 1'])
  expect(screen.getByText('الفترة محسوبة على تاريخ الدفع.')).toBeInTheDocument()
  expect(labels()).toEqual(['الفترة', 'الزبون', 'المبلغ أكثر من (د.أ)', 'طريقة الدفع'])
})

it('shows another method when it has an amount', async () => {
  collection.totals.other = '5.000'
  open('?report=collection')
  await screen.findByText('5.000')
  expect(totals()).toContain('أخرى 5.000')
  collection.totals.other = '0.000'
})

it('shows the ages of the debts, until today only', async () => {
  const router = open()
  await screen.findByRole('row', { name: /خالد/ })
  await userEvent.selectOptions(field('الفترة'), 'هذه السنة')
  await userEvent.click(tab('أعمار الديون'))
  expect(await cells(/محمد/)).toEqual(['110.000', '40.000', '0.000', '150.000', ''])
  expect(await cells(/رنا/)).toEqual(['0.000', '70.000', '0.000', '70.000', 'متأخر'])
  expect(totals()).toEqual([
    'مجموع الديون 667.750',
    'حتى 30 يومًا 237.750',
    '31 إلى 60 يومًا 110.000',
    'أكثر من 60 يومًا 320.000',
  ])
  expect(labels()).toEqual(['الزبون', 'المبلغ أكثر من (د.أ)'])
  expect(
    screen.getByText('العمر محسوب من تاريخ الفاتورة حتى اليوم، على المتبقي منها فقط.'),
  ).toBeInTheDocument()
  expect(address(router)).toBe('?report=ageing')
  expect(asked.at(-1)).toBe('ageing?page=0')
})

it('moves to the first field when the filters of the ages are cleared', async () => {
  const router = open('?report=ageing&amount=5')
  await userEvent.click(await screen.findByRole('button', { name: 'مسح الفلاتر' }))
  await waitFor(() => expect(address(router)).toBe('?report=ageing'))
  expect(field('الزبون')).toHaveFocus()
})

it('asks for a customer, and then shows every invoice with its items and payments', async () => {
  const router = open('?report=customer-details')
  expect(await screen.findByText('اختر زبونًا من الفلاتر لعرض تفاصيله.')).toBeInTheDocument()
  expect(field('الزبون')).toBeValid()
  expect(asked).toEqual([])
  expect(labels()).toEqual(['الفترة', 'الزبون'])

  await userEvent.type(field('الزبون'), 'محمد')
  await userEvent.click(await screen.findByRole('option', { name: /محمد العلي/ }))
  const items = await screen.findByRole('table', { name: 'سلع فاتورة 1036' })
  expect(address(router)).toBe('?report=customer-details&customerId=5')
  expect(asked).toEqual(['customer-details?customerId=5&page=0'])
  expect(rowsOf(items)).toEqual(['شاحن سريع 2 23.000 46.000', 'سماعات سلكية 1 44.000 44.000'])
  expect(rowsOf(screen.getByRole('table', { name: 'دفعات فاتورة 1036' }))).toEqual([
    'R-2094 نقدًا 25/12/2026 50.000',
  ])
  // The same payment, with what went to this debt
  expect(rowsOf(screen.getByRole('table', { name: 'دفعات دين قديم 1012' }))).toEqual([
    'R-2094 نقدًا 25/12/2026 20.000',
  ])
  expect(screen.queryByRole('table', { name: 'سلع دين قديم 1012' })).not.toBeInTheDocument()
  expect(screen.getByText('دين قديم من الدفتر، بلا سلع.')).toBeInTheDocument()
  const heading = screen.getByRole('heading', { name: 'فاتورة 1036' })
  expect(heading.parentElement).toHaveTextContent(
    'فاتورة 103615/11/2026المجموع 90.000المدفوع 50.000المتبقي 40.000',
  )
  expect(totals()).toEqual([
    'عدد الفواتير 1',
    'ديون قديمة 1',
    'المجموع 130.000',
    'المدفوع 50.000',
    'المتبقي 80.000',
  ])
})

it('says that nothing is paid, or that the customer has no invoices', async () => {
  const [sale, debt] = details.items
  details.items = [
    { ...sale, payments: [] },
    { ...debt, payments: [] },
  ]
  open('?report=customer-details&customerId=5')
  expect(await screen.findByText('لا توجد دفعات على هذه الفاتورة.')).toBeInTheDocument()
  expect(screen.getByText('لا توجد دفعات على هذا الدين.')).toBeInTheDocument()
  details.items = [sale, debt]

  total = 0
  await userEvent.selectOptions(field('الفترة'), 'اليوم')
  expect(
    await screen.findByText('لا توجد فواتير لهذا الزبون في الفترة المختارة.'),
  ).toBeInTheDocument()
  expect(screen.queryByRole('heading', { level: 2 })).not.toBeInTheDocument()
})

it('turns the pages of the details', async () => {
  total = 45
  const router = open('?report=customer-details&customerId=5')
  await userEvent.click(await screen.findByRole('button', { name: 'التالي' }))
  await waitFor(() => expect(address(router)).toBe('?report=customer-details&customerId=5&page=2'))
  expect(await screen.findByText('من 21 إلى 40، المجموع 45')).toBeInTheDocument()
  expect(scrollIntoView).toHaveBeenCalled()
})

it('opens the report of a link as it was sent', async () => {
  open(
    '?report=invoices&period=BETWEEN&from=2026-11-01&to=2026-11-30&customerId=5&amount=100&basis=TOTAL&status=LATE&page=2',
  )
  await waitFor(() => expect(field('الزبون')).toHaveValue('محمد العلي، 0790000101'))
  expect(field('الفترة')).toHaveValue('BETWEEN')
  expect(field('من')).toHaveValue('2026-11-01')
  expect(field('إلى')).toHaveValue('2026-11-30')
  expect(field('المبلغ أكثر من (د.أ)')).toHaveValue('100')
  expect(field('المبلغ يُقاس على')).toHaveValue('TOTAL')
  expect(field('الحالة')).toHaveValue('LATE')
  expect(asked[0]).toBe(
    'invoices?period=BETWEEN&from=2026-11-01&to=2026-11-30&customerId=5&amount=100&basis=TOTAL&status=LATE&page=1',
  )
})

it('writes every filter in the address, and asks once for a typed number', async () => {
  const router = open('?report=customers&page=2')
  await screen.findByRole('row', { name: /خالد/ })
  await userEvent.type(field('المبلغ أكثر من (د.أ)'), '١٠٠')
  await waitFor(() => expect(address(router)).toBe('?report=customers&amount=100'))
  await userEvent.selectOptions(field('الحالة'), 'متأخرة')
  await waitFor(() => expect(address(router)).toBe('?report=customers&amount=100&status=LATE'))
  await waitFor(() =>
    expect(asked).toEqual([
      'customers?page=1',
      'customers?amount=100&page=0',
      'customers?amount=100&status=LATE&page=0',
    ]),
  )
})

it('does not lose what is typed when a choice comes before the end of the delay', async () => {
  const router = open()
  await screen.findByRole('row', { name: /خالد/ })
  await userEvent.type(field('عدد الفواتير أكثر من'), '1')
  await userEvent.selectOptions(field('الفترة'), 'هذه السنة')
  await waitFor(() => expect(address(router)).toBe('?report=customers&period=YEAR&count=1'))
  expect(field('عدد الفواتير أكثر من')).toHaveValue('1')
})

it('goes back and forward between the reports with their filters', async () => {
  const router = open()
  await screen.findByRole('row', { name: /خالد/ })
  await userEvent.type(field('المبلغ أكثر من (د.أ)'), '7')
  await waitFor(() => expect(address(router)).toBe('?report=customers&amount=7'))
  await userEvent.click(tab('الفواتير'))
  await userEvent.click(await screen.findByRole('link', { name: 'فاتورة 1036' }))
  await screen.findByText('الفاتورة نفسها')

  await act(() => router.navigate(-1))
  await screen.findByRole('link', { name: 'فاتورة 1036' })
  expect(field('المبلغ أكثر من (د.أ)')).toHaveValue('7')
  await act(() => router.navigate(-1))
  await screen.findByRole('row', { name: /خالد/ })
  expect(field('المبلغ أكثر من (د.أ)')).toHaveValue('7')
  await act(() => router.navigate(-1))
  await waitFor(() => expect(field('المبلغ أكثر من (د.أ)')).toHaveValue(''))
  expect(asked.at(-1)).toBe('customers?page=0')
  await act(() => router.navigate(1))
  await waitFor(() => expect(field('المبلغ أكثر من (د.أ)')).toHaveValue('7'))
})

it('clears the filters and stays on the report', async () => {
  const router = open('?report=collection&method=CLIQ&amount=5')
  await userEvent.click(await screen.findByRole('button', { name: 'مسح الفلاتر' }))
  await waitFor(() => expect(address(router)).toBe('?report=collection'))
  expect(field('طريقة الدفع')).toHaveValue('')
  expect(field('الفترة')).toHaveFocus()
  expect(screen.queryByRole('button', { name: 'مسح الفلاتر' })).not.toBeInTheDocument()
})

it('chooses a customer, active or stopped', async () => {
  const router = open('?report=invoices')
  await userEvent.type(await screen.findByLabelText('الزبون'), 'محمد')
  await userEvent.click(await screen.findByRole('option', { name: /محمد العلي/ }))
  await waitFor(() => expect(address(router)).toBe('?report=invoices&customerId=5'))
  expect(field('الزبون')).toHaveValue('محمد العلي، 0790000101')
  expect(
    String(fetchMock.mock.calls.find(([path]) => String(path).includes('/customers?q'))![0]),
  ).not.toContain('active')
})

it('says at the field that the start is after the end, and shows no report', async () => {
  open('?report=invoices&period=BETWEEN&from=2026-12-02&to=2026-12-01')
  expect(await screen.findByText('اختر تاريخ بداية قبل تاريخ النهاية')).toBeInTheDocument()
  expect(field('من')).toBeInvalid()
  expect(field('إلى')).toBeValid()
  expect(screen.queryByRole('table')).not.toBeInTheDocument()
  expect(screen.queryByText('لا توجد نتائج بهذه الفلاتر.')).not.toBeInTheDocument()
  expect(screen.queryByRole('definition')).not.toBeInTheDocument()
  expect(asked).toEqual([])
})

it.each([
  '?report=x&period=x&status=x&page=x',
  '?report=customers&from=x&customerId=x',
  '?%E0%A4%A',
])('opens with the broken address %s', async (search) => {
  open(search)
  await screen.findByRole('row', { name: /خالد/ })
  expect(asked).toEqual(['customers?page=0'])
})

it('shows a broken number of the address with its error', async () => {
  open('?report=customers&amount=abc&count=-1')
  expect(await screen.findByLabelText('المبلغ أكثر من (د.أ)')).toHaveValue('abc')
  expect(screen.getAllByRole('alert')).toHaveLength(2)
  expect(asked).toEqual([])
})

it('shows what the server refuses at its field', async () => {
  refusal = Response.json(
    { code: 'VALIDATION_FAILED', detail: 'راجع الحقول', errors: { customerId: 'غير موجود' } },
    { status: 422 },
  )
  open('?report=invoices&customerId=77')
  expect(await screen.findByText('غير موجود')).toBeInTheDocument()
  expect(field('الزبون')).toHaveValue('زبون رقم 77')
  expect(field('الزبون')).toBeInvalid()
})

it('tries again after a failure', async () => {
  refusal = new Response(null, { status: 500 })
  open()
  await userEvent.click(await screen.findByRole('button', { name: 'إعادة المحاولة' }))
  await waitFor(() => expect(asked).toHaveLength(2))
  refusal = null
  await userEvent.click(await screen.findByRole('button', { name: 'إعادة المحاولة' }))
  await screen.findByRole('row', { name: /خالد/ })
})

it('says that there are no results', async () => {
  total = 0
  open('?report=customers&amount=9')
  expect(await screen.findByText('لا توجد نتائج بهذه الفلاتر.')).toBeInTheDocument()
})

it('turns the pages in the address, from the top of the table', async () => {
  total = 45
  const router = open('?report=customers&status=OPEN')
  await userEvent.click(await screen.findByRole('button', { name: 'التالي' }))
  await waitFor(() => expect(address(router)).toBe('?report=customers&status=OPEN&page=2'))
  expect(scrollIntoView).toHaveBeenCalled()
  expect(await screen.findByText('من 21 إلى 40، المجموع 45')).toBeInTheDocument()
})

it('opens the last page in place of one after it', async () => {
  total = 45
  const router = open('?report=customers&page=900')
  await waitFor(() => expect(address(router)).toBe('?report=customers&page=3'))
  expect(await screen.findByText('من 41 إلى 45، المجموع 45')).toBeInTheDocument()
  expect(router.state.historyAction).toBe('REPLACE')
})

// ---- permissions

it('shows only the reports of the open sections', async () => {
  open('', custom('REPORTS:view', 'INVOICES:view'))
  await screen.findByRole('row', { name: /1036/ })
  expect(screen.queryByRole('button', { name: 'الزبائن' })).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'أعمار الديون' })).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'تفاصيل زبون' })).not.toBeInTheDocument()
  // The search of the customers is closed too
  expect(screen.queryByLabelText('الزبون')).not.toBeInTheDocument()
})

it('says why a link to a closed report does not open', async () => {
  open('?report=collection', custom('REPORTS:view', 'CUSTOMERS:view'))
  expect(await screen.findByText(/لا تملك صلاحية لهذا التقرير/)).toBeInTheDocument()
  expect(asked).toEqual([])
  await userEvent.click(tab('الزبائن'))
  await screen.findByRole('row', { name: /خالد/ })
  expect(screen.queryByRole('columnheader', { name: 'آخر دفعة' })).not.toBeInTheDocument()
})

it('opens the details only with the customers and the invoices', async () => {
  const [sale, debt] = details.items
  details.items = [{ ...sale, payments: null }]
  open(
    '?report=customer-details&customerId=5',
    custom('REPORTS:view', 'CUSTOMERS:view', 'INVOICES:view'),
  )
  await screen.findByRole('table', { name: 'سلع فاتورة 1036' })
  // Not as if nothing was paid
  expect(screen.queryByText(/لا توجد دفعات/)).not.toBeInTheDocument()
  expect(screen.getAllByRole('table')).toHaveLength(1)
  details.items = [sale, debt]
})

it('keeps the details closed without the invoices', async () => {
  open('?report=customer-details&customerId=5', custom('REPORTS:view', 'CUSTOMERS:view'))
  expect(await screen.findByText(/لا تملك صلاحية لهذا التقرير/)).toBeInTheDocument()
  expect(asked).toEqual([])
  expect(screen.getByRole('button', { name: 'أعمار الديون' })).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'تفاصيل زبون' })).not.toBeInTheDocument()
})

it('says why there is no report without an open section', async () => {
  open('', custom('REPORTS:view'))
  expect(await screen.findByText(/لا يوجد تقرير متاح لحسابك/)).toBeInTheDocument()
  expect(screen.queryByRole('button')).not.toBeInTheDocument()
  expect(asked).toEqual([])
})

it.each([
  ['customers', 'خالد النمر', 3],
  ['invoices', 'محمد العلي', 5],
  ['collection', 'محمد العلي', 5],
  ['ageing', 'رنا عودة', 4],
])('opens the account from the name in the report: %s', async (report, name, id) => {
  open(`?report=${report}`)
  for (const link of await screen.findAllByRole('link', { name }))
    expect(link).toHaveAttribute('href', `/customers/${id}`)
})

it('has names without links for who may not see customers', async () => {
  open('?report=invoices', custom('REPORTS:view', 'INVOICES:view'))
  expect(await screen.findAllByText('محمد العلي')).toHaveLength(2)
  expect(screen.queryByRole('link', { name: 'محمد العلي' })).not.toBeInTheDocument()
  expect(screen.getByRole('link', { name: 'فاتورة 1036' })).toBeInTheDocument()
})

it('has invoice numbers without links for who may not open them', async () => {
  open('?report=collection', custom('REPORTS:view', 'PAYMENTS:view'))
  expect((await cells(/R-2094/))[2]).toBe('1012 دين قديم1036')
  expect(screen.queryByRole('link')).not.toBeInTheDocument()
})

const pdfButton = () => screen.getByRole('button', { name: 'تنزيل PDF للطباعة' })

it('downloads what it shows, and not while a filter is changing', async () => {
  total = 45
  const router = open('?report=invoices&status=OPEN&page=2')
  expect(await screen.findByRole('button', { name: 'تنزيل PDF للطباعة' })).toBeInTheDocument()
  await screen.findByRole('link', { name: 'فاتورة 1036' })
  expect(pdfButton()).toBeEnabled()
  await userEvent.type(field('المبلغ أكثر من (د.أ)'), '7')
  expect(pdfButton()).toBeDisabled()
  await waitFor(() => expect(address(router)).toContain('amount=7'))
  await waitFor(() => expect(pdfButton()).toBeEnabled())
  refusal = Response.json({ code: 'PDF_BUSY', detail: 'انتظر قليلًا' }, { status: 503 })
  await userEvent.click(pdfButton())
  expect(await screen.findByRole('alert')).toHaveTextContent('انتظر قليلًا')
  expect(asked.at(-1)).toBe('invoices.pdf?amount=7&status=OPEN')
  // The report itself is still there
  expect(screen.getByRole('link', { name: 'فاتورة 1036' })).toBeInTheDocument()

  // What was said is about the other filters
  refusal = null
  await userEvent.selectOptions(field('الحالة'), 'متأخرة')
  await waitFor(() => expect(screen.queryByRole('alert')).not.toBeInTheDocument())
})

it('has no file for an empty report, a missing customer or a closed report', async () => {
  total = 0
  open()
  await screen.findByText('لا توجد نتائج بهذه الفلاتر.')
  expect(pdfButton()).toBeDisabled()
  await userEvent.click(tab('تفاصيل زبون'))
  expect(pdfButton()).toBeDisabled()
})

it('has no download for a report that is closed to the reader', async () => {
  open('?report=collection', custom('REPORTS:view', 'CUSTOMERS:view'))
  await screen.findByText(/لا تملك صلاحية لهذا التقرير/)
  expect(screen.queryByRole('button', { name: 'تنزيل PDF للطباعة' })).not.toBeInTheDocument()
})
