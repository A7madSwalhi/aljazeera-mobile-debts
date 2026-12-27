import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createRoutes } from '../routes.tsx'
import { sectionGroups } from '../sections.ts'
import type { CurrentUser } from '../session.ts'
import type { CustomerAccount, InvoiceLine, Movement, PaymentLine } from './use-customer.ts'

/** The account of a customer and its statement (UC-07). */

const admin: CurrentUser = {
  id: 1,
  username: 'owner',
  fullName: 'صاحب المحل',
  role: 'ADMIN',
  mustChangePassword: false,
  permissions: [],
}
const viewer: CurrentUser = { ...admin, role: 'VIEWER' }
const custom = (...permissions: string[]): CurrentUser => ({
  ...admin,
  role: 'CUSTOM',
  permissions: ['CUSTOMERS:view', ...permissions],
})
const ALL = ['INVOICES:view', 'PAYMENTS:view']

const counts = { voidReason: null, replaces: null, replacement: null }
const sale: InvoiceLine = {
  ...counts,
  id: 42,
  invoiceNo: 1042,
  type: 'SALE',
  status: 'PARTIALLY_PAID',
  invoiceDate: '2026-12-01',
  totalAmount: '260.000',
  remaining: '110.000',
  notes: null,
  items: ['Tecno Camon 40', 'شاحن سريع'],
  discounted: false,
}
const paid: PaymentLine = {
  ...counts,
  id: 94,
  receiptNo: 2094,
  paidAt: '2026-12-25',
  method: 'CASH',
  amount: '50.000',
  first: false,
  allocations: [{ invoiceId: 36, invoiceNo: 1036, type: 'SALE', amount: '50.000' }],
}
const sold: Movement = {
  ...counts,
  type: 'SALE',
  id: 42,
  number: 1042,
  date: '2026-12-01',
  amount: '260.000',
  balanceAfter: '350.000',
}
const pageOf = <Line,>(...items: Line[]) => ({ items, page: 0, size: 20, total: items.length })

/** A part of design/screens/desktop/Customer.png. */
const account: CustomerAccount = {
  id: 5,
  fullName: 'محمد العلي',
  phone: '0790000101',
  active: true,
  remaining: '150.000',
  invoiced: '385.000',
  paid: '235.000',
  invoices: pageOf<InvoiceLine>(
    sale,
    { ...sale, id: 36, invoiceNo: 1036, items: ['لاصقة'], discounted: true },
    { ...sale, id: 18, invoiceNo: 1018, status: 'PAID', remaining: '0.000', items: ['سماعات'] },
  ),
  payments: pageOf<PaymentLine>(paid, {
    ...paid,
    id: 61,
    receiptNo: 2061,
    paidAt: '2026-12-01',
    method: 'CLIQ',
    amount: '150.000',
    first: true,
    allocations: [
      { invoiceId: 42, invoiceNo: 1042, type: 'SALE', amount: '100.000' },
      { invoiceId: 18, invoiceNo: 1018, type: 'SALE', amount: '50.000' },
    ],
  }),
  statement: pageOf<Movement>(
    sold,
    {
      ...sold,
      type: 'FIRST_PAYMENT',
      id: 61,
      number: 2061,
      amount: '150.000',
      balanceAfter: '200.000',
    },
    {
      ...sold,
      type: 'PAYMENT',
      id: 94,
      number: 2094,
      date: '2026-12-25',
      amount: '50.000',
      balanceAfter: '150.000',
    },
  ),
}

const fetchMock = vi.fn<typeof fetch>()
let user: CurrentUser
/** What the server has now. */
let answer: () => Response
/** The pages that every reading of the account asked for. */
let asked: string[]
let sent: { path: string; body: Record<string, unknown> }[]
let changeAnswer: () => Response | Promise<Response>
const debtSaved = () =>
  Response.json({ id: 50, invoiceNo: 1050, totalAmount: '40.500' }, { status: 201 })

beforeEach(() => {
  vi.useFakeTimers({ now: new Date('2026-12-25T08:00:00Z'), toFake: ['Date'] })
  user = admin
  answer = () => Response.json(account)
  asked = []
  sent = []
  changeAnswer = debtSaved
  Element.prototype.scrollIntoView = () => {}
  vi.stubGlobal('fetch', fetchMock)
  fetchMock.mockImplementation(async (input, init) => {
    const { pathname, search } = new URL(String(input), 'http://shop')
    if (pathname === '/api/auth/me') return Response.json(user)
    if (pathname === '/api/checks')
      return Response.json({
        books: { checkedAt: '2026-12-27T06:00:00Z', failed: false, differences: [] },
        clock: { now: new Date().toISOString(), lastOperationAt: null, behind: false },
      })
    if (pathname === '/api/auth/csrf')
      return Response.json({ headerName: 'X-CSRF-TOKEN', token: 't' })
    if (init?.method === 'POST') {
      sent.push({ path: pathname, body: JSON.parse(String(init.body)) })
      return changeAnswer()
    }
    if (pathname === '/api/customers/5') {
      asked.push(search)
      return answer()
    }
    return Response.json({
      ...paid,
      customerName: 'محمد العلي',
      customerBalance: '150.000',
      voided: null,
    })
  })
})
afterEach(() => {
  vi.useRealTimers()
  vi.unstubAllGlobals()
  fetchMock.mockReset()
})

async function open(shown: Partial<CustomerAccount> = {}, as = admin, path = '/customers/5') {
  user = as
  answer = () => Response.json({ ...account, ...shown })
  const router = createMemoryRouter(createRoutes(sectionGroups), { initialEntries: [path] })
  render(<RouterProvider router={router} />)
  await screen.findByRole('heading', { level: 1, name: shown.fullName ?? 'محمد العلي' })
}

const table = (name: string) => screen.queryByRole('table', { name })
const cells = (name: string) =>
  within(table(name)!)
    .getAllByRole('row')
    .slice(1)
    .map((row) => [...row.children].map((cell) => cell.textContent))
const link = (name: string) => screen.queryByRole('link', { name })
const button = (name: string) => screen.queryByRole('button', { name })
const click = (name: string) => userEvent.click(button(name)!)
const field = (label: string) => screen.getByLabelText(label)

it('shows what remains, every invoice and payment, and the statement', async () => {
  await open({}, viewer)
  expect(document.title).toBe('حساب محمد العلي | الجزيرة موبيل')
  expect(screen.getByText('079 000 0101')).toBeInTheDocument()
  expect(screen.getByText('المتبقي عليه').nextSibling).toHaveTextContent('150.000 د.أ')
  expect(screen.getByText('مجموع فواتيره').nextSibling).toHaveTextContent('385.000 د.أ')
  expect(screen.getByText('المدفوع').nextSibling).toHaveTextContent('235.000 د.أ')
  expect(screen.getByText('سدّد 61% من فواتيره')).toBeInTheDocument()
  expect(cells('كل الفواتير')).toEqual([
    ['1042', '01/12/2026', 'Tecno Camon 40، شاحن سريع', '260.000', '110.000', 'مدفوعة جزئيًا'],
    ['1036', '01/12/2026', 'لاصقةفيها خصم', '260.000', '110.000', 'مدفوعة جزئيًا'],
    ['1018', '01/12/2026', 'سماعات', '260.000', '0.000', 'مسددة'],
  ])
  expect(cells('كل الدفعات')).toEqual([
    ['R-2094', '25/12/2026', '1036', 'نقدًا', '50.000', 'تنزيل PDF للإيصال R-2094'],
    ['R-2061دفعة أولى', '01/12/2026', '10421018', 'كليك', '150.000', 'تنزيل PDF للإيصال R-2061'],
  ])
  expect(cells('كشف الحساب')).toEqual([
    ['01/12/2026', 'فاتورة 1042', '260.000', '350.000'],
    ['01/12/2026', 'دفعة أولى R-2061', '150.000', '200.000'],
    ['25/12/2026', 'دفعة R-2094', '50.000', '150.000'],
  ])
  expect(within(table('كل الفواتير')!).getByRole('link', { name: '1042' })).toHaveAttribute(
    'href',
    '/invoices/42',
  )
  expect(within(table('كل الدفعات')!).getByRole('link', { name: '1036' })).toHaveAttribute(
    'href',
    '/invoices/36',
  )
  expect(screen.queryByRole('navigation', { name: /^صفحات/ })).not.toBeInTheDocument()
})

it('marks what is voided, and links both sides of a correction', async () => {
  const other = { id: 43, number: 1043 }
  await open({
    invoices: pageOf<InvoiceLine>(
      { ...sale, id: 43, invoiceNo: 1043, replaces: { id: 42, number: 1042 } },
      {
        ...sale,
        status: 'VOIDED',
        remaining: null,
        voidReason: 'خطأ في السعر',
        replacement: other,
      },
      {
        ...sale,
        id: 50,
        invoiceNo: 1050,
        type: 'OPENING_BALANCE',
        status: 'VOIDED',
        remaining: null,
        items: [],
        notes: 'صفحة 12',
        voidReason: 'مكرر',
      },
    ),
    payments: pageOf<PaymentLine>(
      { ...paid, id: 95, receiptNo: 2095, replaces: { id: 94, number: 2094 } },
      { ...paid, voidReason: 'خطأ في المبلغ', replacement: { id: 95, number: 2095 } },
    ),
    statement: pageOf<Movement>(
      { ...sold, voidReason: 'خطأ في السعر', replacement: other, balanceAfter: '0.000' },
      { ...sold, type: 'OPENING_BALANCE', id: 50, number: 1050, voidReason: 'مكرر' },
      {
        ...sold,
        type: 'PAYMENT',
        id: 94,
        number: 2094,
        voidReason: 'خطأ في المبلغ',
        replacement: { id: 95, number: 2095 },
      },
      { ...sold, type: 'PAYMENT', id: 95, number: 2095, replaces: { id: 94, number: 2094 } },
    ),
  })
  expect(cells('كل الفواتير').map(([name, , items, , left, status]) => [name, items, left, status]))
    // An old debt is masculine
    .toEqual([
      ['1043بدل 1042', 'Tecno Camon 40، شاحن سريع', '110.000', 'مدفوعة جزئيًا'],
      ['1042ملغاة: خطأ في السعرالبديل 1043', 'Tecno Camon 40، شاحن سريع', '', 'ملغاة'],
      ['دين قديم 1050ملغى: مكرر', 'صفحة 12', '', 'ملغى'],
    ])
  expect(cells('كل الدفعات').map(([name]) => name)).toEqual([
    'R-2095بدل R-2094',
    'R-2094ملغاة: خطأ في المبلغالبديل R-2095',
  ])
  expect(cells('كشف الحساب').map(([, name]) => name)).toEqual([
    'فاتورة 1042ملغاة: خطأ في السعرالبديل 1043',
    'دين قديم 1050ملغى: مكرر',
    'دفعة R-2094ملغاة: خطأ في المبلغالبديل R-2095',
    'دفعة R-2095بدل R-2094',
  ])
  const statement = within(table('كشف الحساب')!)
  expect(statement.getByRole('link', { name: '1043' })).toHaveAttribute('href', '/invoices/43')
  expect(table('كشف الحساب')!.querySelectorAll('s')).toHaveLength(3)
  // Only the one that counts can be changed
  expect(button('إلغاء الإيصال R-2095')).toBeInTheDocument()
  expect(button('إلغاء الإيصال R-2094')).not.toBeInTheDocument()
})

it('shows an empty account', async () => {
  await open({
    remaining: '0.000',
    invoiced: '0.000',
    paid: '0.000',
    invoices: pageOf(),
    payments: pageOf(),
    statement: pageOf(),
  })
  for (const text of ['لا توجد فواتير لهذا الزبون.', 'لا توجد دفعات.', 'لا توجد حركات.'])
    expect(screen.getByText(text)).toBeInTheDocument()
  expect(screen.queryByText(/^سدّد/)).not.toBeInTheDocument()
  // There is nothing to pay
  expect(link('تسجيل دفعة')).not.toBeInTheDocument()
})

// ---- who sees and does what

it.each([
  ['an ADMIN', admin, true, true, true],
  ['a VIEWER', viewer, false, false, false],
  ['payments to add', custom(...ALL, 'PAYMENTS:create'), true, false, false],
  ['invoices to add', custom(...ALL, 'INVOICES:create'), false, true, false],
])('gives %s only the allowed actions', async (_, as, pays, sells, addsDebt) => {
  await open({}, as)
  expect(link('تسجيل دفعة')?.getAttribute('href')).toBe(
    pays ? '/payments/new?customer=5' : undefined,
  )
  const inPage = document.querySelector('a[href="/invoices/new?customer=5"]')
  expect(inPage !== null).toBe(sells)
  expect(button('إضافة دين قديم') !== null).toBe(addsDebt)
})

it.each([
  ['nothing else', custom(), false, false],
  ['invoices', custom('INVOICES:view'), true, false],
  ['payments', custom('PAYMENTS:view'), false, true],
])('with %s to see, the closed sections stay closed', async (_, as, invoices, payments) => {
  await open(
    {
      statement: null,
      ...(!invoices && { invoices: null, invoiced: null, paid: null }),
      ...(!payments && { payments: null }),
    },
    as,
  )
  expect(screen.getByText('المتبقي عليه').nextSibling).toHaveTextContent('150.000 د.أ')
  expect(table('كل الفواتير') !== null).toBe(invoices)
  expect(screen.queryByText('المدفوع') !== null).toBe(invoices)
  expect(table('كل الدفعات') !== null).toBe(payments)
  expect(table('كشف الحساب')).not.toBeInTheDocument()
  expect(screen.getByText(/^يظهر الكشف لمن يملك مشاهدة الفواتير والدفعات معًا/)).toBeVisible()
  // The number of the invoice is on the receipt, and its page is closed
  if (payments) {
    expect(cells('كل الدفعات')[0][2]).toBe('1036')
    expect(link('1036')).not.toBeInTheDocument()
  }
})

it.each([
  [admin, true, 'تُقبل له فاتورة أو دين قديم بتاريخ قبل اليوم فقط.'],
  [custom(...ALL, 'INVOICES:create'), false, 'لا تُسجل له فواتير جديدة.'],
])(
  'keeps the account of a stopped customer, and says what is accepted',
  async (as, sells, text) => {
    await open({ active: false }, as)
    expect(screen.getByText('موقوف')).toBeInTheDocument()
    expect(screen.getByText(/^الزبون موقوف، وحسابه وكشفه محفوظان/)).toHaveTextContent(text)
    expect(document.querySelector('a[href="/invoices/new?customer=5"]') !== null).toBe(sells)
    expect(button('إضافة دين قديم') !== null).toBe(sells)
    expect(cells('كشف الحساب')).toHaveLength(3)
  },
)

it('is closed without the customers, and unknown for a wrong number', async () => {
  user = { ...custom(...ALL), permissions: ALL }
  const router = createMemoryRouter(createRoutes(sectionGroups), {
    initialEntries: ['/customers/5'],
  })
  render(<RouterProvider router={router} />)
  expect(await screen.findByText(/لا تملك صلاحية/)).toBeInTheDocument()
  user = admin
  await router.navigate('/customers/abc')
  await waitFor(() => expect(screen.queryByText(/لا تملك صلاحية/)).not.toBeInTheDocument())
  expect(asked).toEqual([])
})

// ---- reading

it('opens the statement at its end and turns the pages of each list alone', async () => {
  await open({
    invoices: { ...account.invoices!, total: 45 },
    statement: { ...account.statement!, page: 2, total: 43 },
  })
  expect(asked).toEqual(['?invoicesPage=0&paymentsPage=0'])
  expect(screen.queryByRole('navigation', { name: 'صفحات كل الدفعات' })).not.toBeInTheDocument()
  const pages = (name: string) => within(screen.getByRole('navigation', { name: `صفحات ${name}` }))
  expect(pages('كشف الحساب').getByText('من 41 إلى 43، المجموع 43')).toBeInTheDocument()
  expect(pages('كشف الحساب').getByRole('button', { name: 'التالي' })).toBeDisabled()
  await userEvent.click(pages('كشف الحساب').getByRole('button', { name: 'السابق' }))
  await userEvent.click(pages('كل الفواتير').getByRole('button', { name: 'التالي' }))
  expect(asked.slice(1)).toEqual([
    '?invoicesPage=0&paymentsPage=0&statementPage=1',
    '?invoicesPage=1&paymentsPage=0&statementPage=1',
  ])
})

it('says why the account did not open, and why it was not renewed', async () => {
  answer = () => refusal(500)
  const router = createMemoryRouter(createRoutes(sectionGroups), {
    initialEntries: ['/customers/5'],
  })
  render(<RouterProvider router={router} />)
  await screen.findByRole('alert')
  answer = () => Response.json({ ...account, invoices: { ...account.invoices, total: 45 } })
  await click('إعادة المحاولة')
  await screen.findByRole('heading', { level: 1, name: 'محمد العلي' })
  answer = () => refusal(500)
  await click('التالي')
  expect(await screen.findByRole('alert')).toBeInTheDocument()
  expect(cells('كشف الحساب')).toHaveLength(3)
})

it('does not try again for a customer who does not exist', async () => {
  answer = () => refusal(404)
  render(
    <RouterProvider
      router={createMemoryRouter(createRoutes(sectionGroups), { initialEntries: ['/customers/5'] })}
    />,
  )
  expect(await screen.findByText('الزبون غير موجود')).toBeInTheDocument()
  expect(button('إعادة المحاولة')).not.toBeInTheDocument()
  expect(link('العودة إلى المدينين')).toHaveAttribute('href', '/')
})
const refusal = (status: number) =>
  Response.json({ status, code: 'X', detail: 'الزبون غير موجود' }, { status })

// ---- a payment of the list

it('voids a payment and renews the whole account', async () => {
  await open()
  await click('إلغاء الإيصال R-2094')
  await screen.findByText('الرصيد بعد الإلغاء')
  await userEvent.type(field('سبب الإلغاء'), 'مكررة')
  changeAnswer = () =>
    Response.json({ ...paid, customerName: 'محمد العلي', customerBalance: '200.000' })
  answer = () => Response.json({ ...account, remaining: '200.000' })
  await click('نعم، تأكيد الإلغاء')
  const message = await screen.findByRole('status')
  expect(message).toHaveTextContent('أُلغي الإيصال R-2094. رصيد محمد العلي الآن 200.000 د.أ.')
  expect(message.parentElement).toHaveFocus()
  expect(sent).toEqual([{ path: '/api/payments/94/void', body: { reason: 'مكررة' } }])
  await waitFor(() =>
    expect(screen.getByText('المتبقي عليه').nextSibling).toHaveTextContent('200.000 د.أ'),
  )
})

it('opens the correction above the statement, and closes it with the old debt', async () => {
  await open()
  await click('تصحيح الإيصال R-2094')
  const amount = await screen.findByLabelText('المبلغ الصحيح (د.أ)')
  expect(
    amount.compareDocumentPosition(table('كشف الحساب')!) & Node.DOCUMENT_POSITION_FOLLOWING,
  ).toBeTruthy()
  await click('رجوع')
  expect(button('تصحيح الإيصال R-2094')).toHaveFocus()
  await click('تصحيح الإيصال R-2094')
  await click('إضافة دين قديم')
  expect(screen.queryByLabelText('سبب التصحيح')).not.toBeInTheDocument()
})

it('offers the correction of a past payment to an ADMIN only (BR-17)', async () => {
  await open({}, custom(...ALL, 'PAYMENTS:edit'))
  expect(button('تصحيح الإيصال R-2094')).toBeInTheDocument()
  expect(button('إلغاء الإيصال R-2061')).toBeInTheDocument()
  expect(button('تصحيح الإيصال R-2061')).not.toBeInTheDocument()
})

// ---- an old debt

const AMOUNT = 'المبلغ المتبقي (د.أ)'
const DATE = 'تاريخ الدين'
const setDate = (value: string) => fireEvent.change(field(DATE), { target: { value } })
const KEY = expect.stringMatching(/^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/)

it('adds an old debt and shows it in the account', async () => {
  await open()
  await click('إضافة دين قديم')
  expect(screen.getByRole('heading', { name: 'دين قديم من الدفتر' })).toBeInTheDocument()
  expect(field(AMOUNT)).toHaveFocus()
  await userEvent.type(field(AMOUNT), '٤٠٫٥')
  setDate('2025-03-10')
  await userEvent.type(field('ملاحظة (اختياري)'), ' صفحة 12 ')
  await click('حفظ الدين القديم')

  const message = await screen.findByText(/أُضيف دين قديم/)
  expect(message).toHaveTextContent('أُضيف دين قديم بقيمة 40.500 د.أ بتاريخ 10/03/2025.')
  expect(message.closest('[tabindex]')).toHaveFocus()
  expect(sent).toEqual([
    {
      path: '/api/customers/5/opening-balances',
      body: { requestKey: KEY, amount: '40.5', date: '2025-03-10', notes: 'صفحة 12' },
    },
  ])
  await waitFor(() => expect(asked).toHaveLength(2))
})

it('shows the mistakes of an old debt before sending', async () => {
  await open()
  await click('إضافة دين قديم')
  await click('حفظ الدين القديم')
  expect(field(AMOUNT)).toHaveFocus()
  expect(field(AMOUNT)).toHaveAccessibleDescription(/أكبر من صفر/)
  expect(field(DATE)).toHaveAccessibleDescription('اختر تاريخ الدين')
  expect(sent).toEqual([])
})

it('offers a stopped customer an old debt, and shows the refusal under the date', async () => {
  const date = 'هذا الزبون موقوف. اختر تاريخًا قبل اليوم، أو فعّله أولًا'
  changeAnswer = () =>
    Response.json({ code: 'VALIDATION_FAILED', detail: 'x', errors: { date } }, { status: 422 })
  await open({ active: false })
  await click('إضافة دين قديم')
  await userEvent.type(field(AMOUNT), '40.5')
  setDate('2025-03-10')
  await click('حفظ الدين القديم')
  await waitFor(() => expect(field(DATE)).toHaveFocus())
  expect(field(DATE)).toHaveAccessibleDescription(date)
  expect(field(AMOUNT)).toHaveValue('40.5')

  changeAnswer = debtSaved
  await click('حفظ الدين القديم')
  expect(await screen.findByText(/أُضيف دين قديم/)).toBeInTheDocument()
})

it('saves an old debt once for two clicks, and with the same key after a lost answer', async () => {
  let fail: (error: Error) => void = () => {}
  changeAnswer = () => new Promise((_, reject) => (fail = reject))
  await open()
  await click('إضافة دين قديم')
  await userEvent.type(field(AMOUNT), '40')
  setDate('2025-03-10')
  await click('حفظ الدين القديم')
  await click('حفظ الدين القديم')
  await waitFor(() => expect(sent).toHaveLength(1))
  fail(new TypeError('Failed to fetch'))
  expect(await screen.findByText(/احفظه مرة أخرى كما هو، ولن يتكرر/)).toBeInTheDocument()
  changeAnswer = debtSaved
  await click('حفظ الدين القديم')
  expect(await screen.findByText(/أُضيف دين قديم/)).toBeInTheDocument()
  expect(sent).toHaveLength(2)
  expect(sent[1].body.requestKey).toBe(sent[0].body.requestKey)
})

it('goes back from an old debt to its button and reads the account again', async () => {
  await open()
  await click('إضافة دين قديم')
  await click('رجوع')
  expect(button('إضافة دين قديم')).toHaveFocus()
  await waitFor(() => expect(asked).toHaveLength(2))
})
