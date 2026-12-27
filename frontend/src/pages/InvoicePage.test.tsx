import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createRoutes } from '../routes.tsx'
import { saveFile } from '../save-file.ts'
import { sectionGroups } from '../sections.ts'
import type { CurrentUser } from '../session.ts'
import type { Invoice } from './use-invoice.ts'

vi.mock('../save-file.ts', () => ({ saveFile: vi.fn() }))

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

/** The invoice of design/screens/desktop/Invoice1036.png. */
const partial: Invoice = {
  id: 36,
  invoiceNo: 1036,
  type: 'SALE',
  status: 'PARTIALLY_PAID',
  customerId: 5,
  customerName: 'محمد العلي',
  invoiceDate: '2026-11-15',
  dueDate: null,
  notes: null,
  totalAmount: '70.000',
  paid: '50.000',
  remaining: '20.000',
  discountTotal: '4.000',
  items: [
    {
      id: 1,
      productId: 26,
      description: 'شاحن سريع',
      category: 'إكسسوارات',
      quantity: 2,
      unitPrice: '23.000',
      listPrice: '25.000',
      discount: '2.000',
      lineTotal: '46.000',
    },
    {
      id: 2,
      productId: 230,
      description: 'سماعات سلكية',
      category: 'إكسسوارات',
      quantity: 2,
      unitPrice: '12.000',
      listPrice: null,
      discount: null,
      lineTotal: '24.000',
    },
  ],
  payments: [
    {
      id: 7,
      receiptNo: 2094,
      paidAt: '2026-11-15',
      method: 'CASH',
      amount: '30.000',
      remainingAfter: '40.000',
      first: true,
      replacesNo: null,
    },
    {
      id: 9,
      receiptNo: 2101,
      paidAt: '2026-12-25',
      method: 'CLIQ',
      amount: '20.000',
      remainingAfter: '20.000',
      first: false,
      replacesNo: null,
    },
  ],
  voidedPayments: [],
  voided: null,
  replaces: null,
}
const unpaid: Invoice = {
  ...partial,
  status: 'UNPAID',
  paid: '0.000',
  remaining: '70.000',
  payments: [],
}
const paid: Invoice = { ...partial, status: 'PAID', paid: '70.000', remaining: '0.000' }
const voided: Invoice = {
  ...partial,
  status: 'VOIDED',
  paid: null,
  remaining: null,
  payments: [],
  voided: { at: '2026-12-10T10:00:00Z', by: 'سارة', reason: 'سعر خاطئ', replacement: null },
}

const fetchMock = vi.fn<typeof fetch>()
let user: CurrentUser
/** By the number in the address. */
let answers: Record<string, () => Response>
/** The answer to a void, and the reasons that were sent. */
let voidAnswer: () => Response | Promise<Response>
let reasons: unknown[]

beforeEach(() => {
  vi.useFakeTimers({ now: new Date('2026-12-26T08:00:00Z'), toFake: ['Date'] })
  user = admin
  reasons = []
  vi.stubGlobal('fetch', fetchMock)
  fetchMock.mockImplementation(async (input, init) => {
    const path = String(input)
    if (path === '/api/checks')
      return Response.json({
        books: { checkedAt: '2026-12-27T06:00:00Z', failed: false, differences: [] },
        clock: { now: new Date().toISOString(), lastOperationAt: null, behind: false },
      })
    if (path === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 't' })
    if (path === '/api/invoices/36/void') {
      reasons.push(JSON.parse(String(init?.body)))
      return voidAnswer()
    }
    const id = /^\/api\/invoices\/(\d+)$/.exec(path)?.[1]
    return id ? answers[id]() : Response.json(user)
  })
})
afterEach(() => {
  vi.useRealTimers()
  vi.unstubAllGlobals()
  fetchMock.mockReset()
  vi.mocked(saveFile).mockReset()
})

async function open(invoice: Invoice | (() => Response), as = admin) {
  user = as
  answers = { 36: typeof invoice === 'function' ? invoice : () => Response.json(invoice) }
  return openPath('/invoices/36')
}

async function openPath(path: string) {
  const router = createMemoryRouter(createRoutes(sectionGroups), { initialEntries: [path] })
  render(<RouterProvider router={router} />)
  await screen.findByRole('heading', { level: 1 })
  return router
}

const heading = (name: string) => screen.findByRole('heading', { level: 1, name })
const fact = (label: string) => screen.getByText(label, { selector: 'dt' }).nextElementSibling
const payButton = () => screen.queryByRole('link', { name: 'تسجيل دفعة' })
const cells = (table: string) =>
  within(screen.getByRole('table', { name: table }))
    .getAllByRole('row')
    .map((row) => [...row.children].map((cell) => cell.textContent))

it('shows the items, the payments and what remains', async () => {
  await open(partial, { ...admin, role: 'VIEWER' })
  await heading('فاتورة 1036')
  expect(document.title).toBe('فاتورة 1036 | الجزيرة موبيل')
  expect(screen.getByText('مدفوعة جزئيًا')).toBeInTheDocument()
  expect(screen.getByText(/تاريخ الفاتورة/).textContent).toBe(
    'محمد العلي، تاريخ الفاتورة 15/11/2026، دون تاريخ استحقاق',
  )
  expect(fact('المتبقي')).toHaveTextContent('20.000 د.أ')
  expect(fact('مجموع الفاتورة')).toHaveTextContent('70.000 د.أ')
  expect(fact('المدفوع')).toHaveTextContent('50.000 د.أ')
  expect(fact('مجموع الخصم')).toHaveTextContent('4.000 د.أ')
  expect(cells('السلع في الفاتورة')).toEqual([
    ['السلعة', 'التصنيف', 'الكمية', 'السعر وقت البيع (د.أ)', 'المجموع (د.أ)'],
    ['شاحن سريعخصم', 'إكسسوارات', '2', '23.000الأصلي 25.000خصم 2.000 للقطعة', '46.000'],
    ['سماعات سلكية', 'إكسسوارات', '2', '12.000', '24.000'],
  ])
  expect(cells('الدفعات')).toEqual([
    ['الإيصال', 'التاريخ', 'طريقة الدفع', 'القيمة (د.أ)', 'المتبقي بعدها (د.أ)', 'الإجراء'],
    ['R-2094', '15/11/2026', 'نقدًا، دفعة أولى', '30.000', '40.000', 'تنزيل PDF للإيصال R-2094'],
    ['R-2101', '25/12/2026', 'كليك', '20.000', '20.000', 'تنزيل PDF للإيصال R-2101'],
  ])
})

// ---- printing

const printButton = () => screen.queryByRole('button', { name: 'تنزيل PDF للطباعة' })

it('prints the invoice and each of its payments, also for a VIEWER', async () => {
  await open(partial, { ...admin, role: 'VIEWER' })
  await heading('فاتورة 1036')
  const normal = fetchMock.getMockImplementation()!
  const printed: string[] = []
  fetchMock.mockImplementation(async (input, init) => {
    if (!String(input).endsWith('/pdf')) return normal(input, init)
    printed.push(String(input))
    return new Response('%PDF', {
      headers: { 'Content-Disposition': "attachment; filename*=UTF-8''file.pdf" },
    })
  })
  await userEvent.click(printButton()!)
  await userEvent.click(screen.getByRole('button', { name: 'تنزيل PDF للإيصال R-2101' }))
  await waitFor(() => expect(screen.getAllByText('نُزّل الملف.')).toHaveLength(2))
  expect(printed).toEqual(['/api/invoices/36/pdf', '/api/payments/9/pdf'])
  expect(saveFile).toHaveBeenCalledTimes(2)
})

it('shows why the server prints nothing, when someone voided it meanwhile', async () => {
  await open(partial)
  await heading('فاتورة 1036')
  const normal = fetchMock.getMockImplementation()!
  const detail = 'هذه الفاتورة ملغاة، فلا تُطبع للزبون.'
  fetchMock.mockImplementation(async (input, init) =>
    String(input).endsWith('/pdf')
      ? Response.json({ code: 'INVOICE_ALREADY_VOIDED', detail }, { status: 409 })
      : normal(input, init),
  )
  await userEvent.click(printButton()!)
  expect(await screen.findByRole('alert')).toHaveTextContent(detail)
})

it('has nothing to print for a voided invoice', async () => {
  await open(voided)
  await screen.findByText('سعر خاطئ')
  expect(printButton()).not.toBeInTheDocument()
})

it('prints the invoice for whoever may only see invoices', async () => {
  await open({ ...partial, payments: null, voidedPayments: null }, custom('INVOICES:view'))
  await heading('فاتورة 1036')
  expect(printButton()).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: /الإيصال/ })).not.toBeInTheDocument()
})

it.each([
  ['غير مدفوعة', unpaid, true],
  ['مدفوعة جزئيًا', partial, true],
  ['مسددة', paid, false],
  ['ملغاة', voided, false],
])(
  'with the status %s the payment button shows only while something remains',
  async (label, invoice, shown) => {
    await open(invoice)
    expect(await screen.findByText(label)).toBeInTheDocument()
    expect(payButton() !== null).toBe(shown)
  },
)

it('takes the payment button to the payment of this customer', async () => {
  await open(partial)
  await heading('فاتورة 1036')
  expect(payButton()).toHaveAttribute('href', '/payments/new?customer=5&invoice=36')
})

it.each([
  ['a VIEWER', { ...admin, role: 'VIEWER' } as CurrentUser, false],
  ['payments to view', custom('INVOICES:view', 'PAYMENTS:view'), false],
  ['payments to add', custom('INVOICES:view', 'PAYMENTS:view', 'PAYMENTS:create'), true],
])('with %s the payment button follows the permission', async (_, as, shown) => {
  await open(partial, as)
  await heading('فاتورة 1036')
  expect(payButton() !== null).toBe(shown)
})

it('says that nothing was paid yet, and leaves out an absent discount', async () => {
  await open({ ...unpaid, discountTotal: null })
  await heading('فاتورة 1036')
  expect(screen.getByText('لا توجد دفعات.')).toBeInTheDocument()
  expect(fact('المدفوع')).toHaveTextContent('0.000 د.أ')
  expect(screen.queryByText('مجموع الخصم')).not.toBeInTheDocument()
})

it.each([
  ['2026-12-25', 'استحقت في 25/12/2026'],
  ['2026-12-26', 'تستحق في 26/12/2026'],
])('with the due date %s says %s', async (dueDate, text) => {
  await open({ ...partial, dueDate })
  expect(await screen.findByText(new RegExp(text))).toBeInTheDocument()
})

it('says who voided it, when and why, and opens the replacement', async () => {
  const replacement = { id: 40, invoiceNo: 1040 }
  const router = await open({ ...voided, voided: { ...voided.voided!, replacement } })
  answers[40] = () => Response.json({ ...unpaid, id: 40, invoiceNo: 1040 })
  await heading('فاتورة 1036')
  expect(screen.getByText('سعر خاطئ')).toBeInTheDocument()
  expect(fact('من ألغى')).toHaveTextContent('سارة')
  expect(fact('وقت الإلغاء')).toHaveTextContent('10/12/2026، 13:00')
  expect(screen.queryByText('المتبقي')).not.toBeInTheDocument()

  await userEvent.click(screen.getByRole('link', { name: 'فاتورة 1040' }))
  await heading('فاتورة 1040')
  expect(router.state.location.pathname).toBe('/invoices/40')
  expect(screen.queryByText('سعر خاطئ')).not.toBeInTheDocument()
})

it('names no replacement when there is none', async () => {
  await open(voided)
  await heading('فاتورة 1036')
  expect(screen.queryByText('البديل')).not.toBeInTheDocument()
})

it('shows an old debt with its note and without items', async () => {
  await open({
    ...partial,
    type: 'OPENING_BALANCE',
    notes: 'من الدفتر',
    items: [],
    discountTotal: null,
  })
  await heading('دين قديم 1036')
  expect(screen.getByText(/تاريخ الدين 15\/11\/2026/)).toBeInTheDocument()
  expect(fact('مجموع الدين')).toHaveTextContent('70.000 د.أ')
  expect(screen.getByText('مدفوع جزئيًا')).toBeInTheDocument()
  expect(fact('ملاحظة')).toHaveTextContent('من الدفتر')
  expect(screen.queryByRole('table', { name: 'السلع في الفاتورة' })).not.toBeInTheDocument()
  expect(screen.getByRole('table', { name: 'الدفعات' })).toBeInTheDocument()
})

it('shows only the invoice to whoever may see nothing else', async () => {
  const items = partial.items.map((item) => ({ ...item, category: null }))
  await open({ ...partial, items, payments: null }, custom('INVOICES:view'))
  await heading('فاتورة 1036')
  expect(screen.getByRole('link', { name: 'كل الفواتير' })).toHaveAttribute('href', '/invoices')
  expect(screen.queryByRole('link', { name: /^العودة/ })).not.toBeInTheDocument()
  expect(screen.getByText('محمد العلي')).toBeInTheDocument()
  expect(screen.queryByRole('link', { name: 'محمد العلي' })).not.toBeInTheDocument()
  expect(screen.queryByText('التصنيف')).not.toBeInTheDocument()
  expect(screen.queryByText('الدفعات على هذه الفاتورة')).not.toBeInTheDocument()
  expect(fact('المدفوع')).toHaveTextContent('50.000 د.أ')
})

it('leads to the account of the customer from the name and from the top', async () => {
  await open(partial)
  await heading('فاتورة 1036')
  for (const name of ['محمد العلي', 'العودة إلى حساب محمد العلي'])
    expect(screen.getByRole('link', { name })).toHaveAttribute('href', '/customers/5')
})

it('says that the invoice does not exist', async () => {
  const problem = { code: 'INVOICE_NOT_FOUND', detail: 'الفاتورة غير موجودة.' }
  await open(() => Response.json(problem, { status: 404 }))
  expect(await screen.findByRole('alert')).toHaveTextContent('الفاتورة غير موجودة.')
  expect(screen.queryByRole('button', { name: 'إعادة المحاولة' })).not.toBeInTheDocument()
})

it('tries again after a failure', async () => {
  await open(() => new Response('', { status: 500 }))
  expect(await screen.findByRole('alert')).toHaveTextContent('حدث خطأ في النظام')
  answers[36] = () => Response.json(partial)
  await userEvent.click(screen.getByRole('button', { name: 'إعادة المحاولة' }))
  await heading('فاتورة 1036')
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
})

it.each(['abc', '0', '9999999999999999999'])('/invoices/%s is not a page', async (id) => {
  await openPath(`/invoices/${id}`)
  await heading('الصفحة غير موجودة')
  expect(fetchMock).not.toHaveBeenCalledWith(
    expect.stringContaining('/api/invoices'),
    expect.anything(),
  )
})

it('is closed without the permission, and does not hide the new invoice', async () => {
  user = custom('CUSTOMERS:view')
  await openPath('/invoices/36')
  await heading('لا تملك صلاحية')
  user = admin
  await openPath('/invoices/new')
  await heading('فاتورة جديدة')
})

// ---- voiding

const voidButton = () => screen.queryByRole('button', { name: 'إلغاء الفاتورة' })
const reasonField = () => screen.getByLabelText('سبب الإلغاء')
const confirmVoid = () =>
  userEvent.click(screen.getByRole('button', { name: 'نعم، تأكيد الإلغاء' }))
const refusal =
  (status: number, code: string, detail: string, errors = {}) =>
  () =>
    Response.json({ status, code, detail, errors }, { status })
const blocked = 'لا يمكن إلغاء الفاتورة لأن عليها دفعات. ألغِ دفعاتها أولًا من حساب الزبون.'

async function askToVoid() {
  await heading('فاتورة 1036')
  await userEvent.click(voidButton()!)
}

it('voids after a reason, and shows the invoice as it is now', async () => {
  await open(unpaid)
  await askToVoid()
  expect(screen.getByRole('dialog', { name: 'إلغاء الفاتورة 1036؟' })).toHaveTextContent(
    'ينقص دين محمد العلي بقيمة 70.000 د.أ',
  )
  await confirmVoid()
  expect(reasonField()).toHaveAccessibleDescription('اكتب السبب')
  expect(reasonField()).toHaveFocus()
  expect(reasons).toEqual([])

  voidAnswer = () => {
    answers[36] = () => Response.json(voided)
    return Response.json({ customerBalance: '12.500' })
  }
  await userEvent.type(reasonField(), '  سعر  خاطئ ')
  await confirmVoid()
  expect(await screen.findByText('ملغاة')).toBeInTheDocument()
  expect(reasons).toEqual([{ reason: 'سعر خاطئ' }])
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  const message = screen.getByRole('status')
  expect(message).toHaveTextContent('تم الإلغاء. رصيد محمد العلي الآن 12.500 د.أ.')
  expect(message.parentElement).toHaveFocus()
  expect(voidButton()).not.toBeInTheDocument()
})

it('hides the balance from whoever may not see it', async () => {
  await open(unpaid, custom('INVOICES:view', 'INVOICES:edit'))
  await askToVoid()
  voidAnswer = () => Response.json({ customerBalance: null })
  await userEvent.type(reasonField(), 'خطأ')
  await confirmVoid()
  expect((await screen.findByRole('status')).textContent).toBe('تم الإلغاء.')
})

it.each([
  ['some', partial],
  ['all', paid],
])('with %s of it paid says what stops the void, and asks nothing', async (_, invoice) => {
  await open(invoice)
  await askToVoid()
  expect(screen.getByRole('alert')).toHaveTextContent(blocked)
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  // The payments themselves are on the page
  expect(cells('الدفعات')).toHaveLength(3)
  expect(reasons).toEqual([])
})

it('shows a payment that was saved after the page opened', async () => {
  await open(unpaid)
  await askToVoid()
  voidAnswer = refusal(422, 'INVOICE_HAS_PAYMENTS', blocked)
  answers[36] = () => Response.json(partial)
  await userEvent.type(reasonField(), 'خطأ')
  await confirmVoid()
  expect(await screen.findByText('مدفوعة جزئيًا')).toBeInTheDocument()
  expect(screen.getByRole('alert')).toHaveTextContent(blocked)
  expect(cells('الدفعات')).toHaveLength(3)
})

it('shows who voided it first', async () => {
  await open(unpaid)
  await askToVoid()
  voidAnswer = refusal(409, 'INVOICE_ALREADY_VOIDED', 'هذه الفاتورة ملغاة سابقًا.')
  answers[36] = () => Response.json(voided)
  await userEvent.type(reasonField(), 'خطأ')
  await confirmVoid()
  expect(await screen.findByText('من ألغى')).toBeInTheDocument()
  expect(screen.getByRole('alert')).toHaveTextContent('هذه الفاتورة ملغاة سابقًا.')
})

it('keeps the reason after a failure, and sends a double click once', async () => {
  await open(unpaid)
  await askToVoid()
  await userEvent.type(reasonField(), 'خطأ')
  voidAnswer = () => new Response('', { status: 500 })
  await confirmVoid()
  expect(await screen.findByRole('alert')).toHaveTextContent('حدث خطأ في النظام')
  expect(reasonField()).toHaveValue('خطأ')

  let finish: (answer: Response) => void = () => {}
  const late = new Promise<Response>((resolve) => (finish = resolve))
  voidAnswer = () => late
  await userEvent.dblClick(screen.getByRole('button', { name: 'نعم، تأكيد الإلغاء' }))
  // Too late to say that nothing changes
  await userEvent.click(screen.getByRole('button', { name: 'رجوع' }))
  expect(screen.getByRole('dialog')).toBeInTheDocument()
  expect(reasons).toHaveLength(2)
  finish(Response.json({ customerBalance: '0.000' }))
  expect(await screen.findByRole('status')).toBeInTheDocument()
})

it('changes nothing when the dialog is closed', async () => {
  await open(unpaid)
  await askToVoid()
  await userEvent.click(screen.getByRole('button', { name: 'رجوع' }))
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  expect(reasons).toEqual([])
})

const oldDebt: Invoice = { ...unpaid, type: 'OPENING_BALANCE', items: [], discountTotal: null }

it.each([
  ['an ADMIN', admin, unpaid, true],
  ['a VIEWER', { ...admin, role: 'VIEWER' } as CurrentUser, unpaid, false],
  ['invoices to add', custom('INVOICES:view', 'INVOICES:create'), unpaid, false],
  ['invoices to edit', custom('INVOICES:view', 'INVOICES:edit'), unpaid, true],
  ['a voided invoice', admin, voided, false],
  ['an old debt and an ADMIN', admin, oldDebt, true],
  ['an old debt and invoices to edit', custom('INVOICES:view', 'INVOICES:edit'), oldDebt, false],
])('with %s the void button follows the permission', async (_, as, invoice, shown) => {
  await open(invoice, as)
  await screen.findByRole('heading', { level: 1, name: /1036/ })
  expect(screen.queryByRole('button', { name: /^إلغاء (الفاتورة|الدين)/ }) !== null).toBe(shown)
})

it('speaks of an old debt as of a debt', async () => {
  await open(oldDebt)
  await userEvent.click(await screen.findByRole('button', { name: 'إلغاء الدين' }))
  const dialog = screen.getByRole('dialog', { name: 'إلغاء الدين القديم 1036؟' })
  expect(dialog).toHaveTextContent('يبقى محفوظًا كملغى مع السبب')
  expect(dialog).not.toHaveTextContent('محفوظة')
})

// ---- correcting

const correctButton = () => screen.queryByRole('button', { name: 'تصحيح الفاتورة' })
const today = { ...unpaid, invoiceDate: '2026-12-26' }
const editor = custom('INVOICES:view', 'INVOICES:edit')

it.each([
  ['an ADMIN and an old invoice', admin, unpaid, true],
  ['invoices to edit and an old invoice', editor, unpaid, false],
  ['invoices to edit and an invoice of today', editor, today, true],
  ['a VIEWER', { ...admin, role: 'VIEWER' } as CurrentUser, today, false],
  ['a voided invoice', admin, voided, false],
  ['an old debt', admin, oldDebt, false],
])('with %s the correct button follows the permission', async (_, as, invoice, shown) => {
  await open(invoice, as)
  await screen.findByRole('heading', { level: 1, name: /1036/ })
  expect(correctButton() !== null).toBe(shown)
})

it('opens the correction, but not over a payment', async () => {
  const router = await open(partial)
  await heading('فاتورة 1036')
  await userEvent.click(correctButton()!)
  expect(screen.getByRole('alert')).toHaveTextContent(blocked.replace('إلغاء', 'تصحيح'))
  // The payment is voided in the meantime
  answers[36] = () => Response.json(unpaid)
  await userEvent.click(correctButton()!)
  await screen.findByText('غير مدفوعة')
  await userEvent.click(correctButton()!)
  await heading('تصحيح الفاتورة 1036')
  expect(router.state.location.pathname).toBe('/invoices/36/correct')
})

it('leads from the replacement to the invoice that it corrects', async () => {
  await open({ ...unpaid, replaces: { id: 30, invoiceNo: 1030 } })
  await heading('فاتورة 1036')
  expect(within(fact('بديل عن') as HTMLElement).getByRole('link')).toHaveAttribute(
    'href',
    '/invoices/30',
  )
})
