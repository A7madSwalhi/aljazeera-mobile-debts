import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createRoutes } from '../routes.tsx'
import { sectionGroups } from '../sections.ts'
import type { CurrentUser } from '../session.ts'
import {
  balanceAfter,
  distribute,
  type OpenInvoice,
  type PaymentPreview,
} from '../payment-rules.ts'

const admin: CurrentUser = {
  id: 1,
  username: 'owner',
  fullName: 'صاحب المحل',
  role: 'ADMIN',
  mustChangePassword: false,
  permissions: [],
}
const cashier: CurrentUser = {
  ...admin,
  role: 'CUSTOM',
  permissions: ['PAYMENTS:view', 'PAYMENTS:create'],
}

const older = invoice(11, 1036, '2026-11-15', '40.000')
const newer = invoice(12, 1042, '2026-12-01', '110.000')

function invoice(id: number, invoiceNo: number, invoiceDate: string, remaining: string) {
  return { id, invoiceNo, type: 'SALE' as OpenInvoice['type'], invoiceDate, remaining }
}

/** As the server works it out from what is open now. */
function previewOf({ amount, paidAt, invoiceIds }: Record<string, unknown>): PaymentPreview {
  const typed = String(amount)
  const payable = invoices.filter(({ id }) => !invoiceIds || (invoiceIds as number[]).includes(id))
  const shares = distribute(typed, payable)
  return {
    customerName: 'محمد العلي',
    amount: typed.includes('.') ? typed : `${typed}.000`,
    paidAt: String(paidAt ?? '2026-12-25'),
    balanceBefore: remaining,
    balanceAfter: balanceAfter(typed, remaining),
    allocations:
      user.role === 'CUSTOM'
        ? null
        : payable
            .filter(({ id }) => shares.has(id))
            .map(({ id, invoiceNo, type }) => ({
              invoiceId: id,
              invoiceNo,
              type,
              amount: shares.get(id)!,
            })),
    similarPayment: null,
  }
}

const fetchMock = vi.fn<typeof fetch>()
const refusal = (status: number, code: string, detail: string, errors = {}) =>
  Response.json({ status, code, detail, errors }, { status })
const tooMuch = (remaining: string) => `المبلغ أكبر من المتبقي على الزبون، وهو ${remaining} د.أ`
const receipt = (amount: string, customerBalance: string) =>
  Response.json({ id: 9, receiptNo: 2096, amount, customerBalance }, { status: 201 })

let user: CurrentUser
/** What the customer owes on the server now. */
let remaining: string
/** What is open on the server now. */
let invoices: OpenInvoice[]
/** The answer to the review: what the server would save now. */
let preview: (request: Record<string, unknown>) => Response | Promise<Response>
let previewed: Record<string, unknown>[]
/** The answer to the save. */
let answer: () => Response | Promise<Response>
let sent: Record<string, unknown>[]
/** Every address that was read, but the session. */
let asked: string[]

beforeEach(() => {
  // 11:00 in Amman. Only the date: the timer of the picker stays real
  vi.useFakeTimers({ now: new Date('2026-12-25T08:00:00Z'), toFake: ['Date'] })
  user = admin
  remaining = '150.000'
  invoices = [older, newer]
  answer = () => receipt('50.000', '100.000')
  preview = (request) => Response.json(previewOf(request))
  previewed = []
  sent = []
  asked = []
  Element.prototype.scrollIntoView = () => {}
  vi.stubGlobal('fetch', fetchMock)
  fetchMock.mockImplementation(async (input, init) => {
    const { pathname } = new URL(String(input), 'http://shop')
    if (pathname === '/api/auth/me') return Response.json(user)
    if (pathname === '/api/auth/csrf')
      return Response.json({ headerName: 'X-CSRF-TOKEN', token: 't' })
    if (pathname === '/api/payments/preview') {
      previewed.push(JSON.parse(String(init!.body)))
      return preview(previewed.at(-1)!)
    }
    if (init?.method === 'POST') {
      sent.push(JSON.parse(String(init.body)))
      return answer()
    }
    asked.push(pathname)
    if (pathname === '/api/payments/customers')
      return Response.json({
        items: [{ id: 5, fullName: 'محمد العلي', phone: '0790000101' }],
        total: 1,
      })
    if (pathname === '/api/payments/customers/5')
      return Response.json({
        id: 5,
        fullName: 'محمد العلي',
        remaining,
        invoices: user.role === 'CUSTOM' ? null : invoices,
      })
    return refusal(404, 'CUSTOMER_NOT_FOUND', 'الزبون غير موجود')
  })
})
afterEach(() => {
  vi.useRealTimers()
  vi.unstubAllGlobals()
  fetchMock.mockReset()
})

/** On a busy machine the first page of the file takes longer than the usual second. */
const FIRST_LOAD = 10_000
vi.setConfig({ testTimeout: 2 * FIRST_LOAD })

async function open(path = '/payments/new?customer=5') {
  const router = createMemoryRouter(createRoutes(sectionGroups), { initialEntries: [path] })
  render(<RouterProvider router={router} />)
  await screen.findByRole('heading', { level: 1 }, { timeout: FIRST_LOAD })
  return router
}
async function openForm(path?: string) {
  const router = await open(path)
  await screen.findByLabelText(AMOUNT)
  return router
}

const AMOUNT = 'المبلغ المدفوع (د.أ)'
const DATE = 'تاريخ الدفعة'
const field = (label: string) => screen.getByLabelText<HTMLInputElement>(label)
const click = (name: string) => userEvent.click(screen.getByRole('button', { name }))
const review = () => click('مراجعة الدفعة')
/** The box of the review, once it is open. */
const reviewed = () => screen.findByRole('group', { name: 'تأكد من المبلغ قبل الحفظ' })
const confirm = () => click('حفظ الدفعة')
async function save() {
  await review()
  await reviewed()
  await confirm()
}
const setDate = (date: string) => fireEvent.change(field(DATE), { target: { value: date } })
const after = () => screen.getByText('الرصيد بعد الدفعة').parentElement
/** Beside the title: the name and what remains. */
const customerLine = () =>
  screen.getAllByText('محمد العلي', { selector: 'p > bdi' })[0].parentElement
const KEY = expect.stringMatching(/^[\da-f-]{36}$/)

// ---- saving

it('saves the typed amount once and shows the receipt', async () => {
  await openForm()
  expect(screen.getByRole('heading', { level: 1 })).toHaveTextContent('تسجيل دفعة')
  expect(customerLine()).toHaveTextContent('محمد العلي، المتبقي 150.000 د.أ')
  expect(screen.getByRole('link', { name: 'العودة إلى حساب محمد العلي' })).toHaveAttribute(
    'href',
    '/customers/5',
  )
  expect(field(AMOUNT)).toHaveFocus()
  expect(after()).toHaveTextContent('150.000')

  await userEvent.type(field(AMOUNT), '٥٠')
  expect(after()).toHaveTextContent('100.000')
  await userEvent.click(screen.getByRole('radio', { name: 'كليك' }))
  await userEvent.dblClick(screen.getByRole('button', { name: 'مراجعة الدفعة' }))
  const box = await reviewed()
  expect(box).toHaveFocus()
  expect(box).toHaveTextContent('50.000 د.أ، كليك، 25/12/2026')
  expect(box).toHaveTextContent('الرصيد الآن150.000 د.أ')
  expect(box).toHaveTextContent('الرصيد بعد الحفظ100.000 د.أ')
  expect(box).toHaveTextContent('تُحسب علىفاتورة 1036: 40.000 د.أفاتورة 1042: 10.000 د.أ')
  expect(within(box).queryByRole('alert')).not.toBeInTheDocument()
  expect(previewed).toHaveLength(1)
  expect(sent).toEqual([])
  await confirm()

  const message = (await screen.findByText(/حُفظت الدفعة/)).closest('[role=status]')
  expect(message).toHaveFocus()
  expect(message).toHaveTextContent('حُفظت الدفعة، إيصال R-2096')
  expect(message).toHaveTextContent('دفع محمد العلي 50.000 د.أ، والمتبقي عليه 100.000 د.أ.')
  expect(customerLine()).toHaveTextContent('100.000')
  expect(screen.getByRole('link', { name: 'قائمة المدينين' })).toHaveAttribute('href', '/')
  expect(sent).toEqual([
    {
      requestKey: KEY,
      customerId: 5,
      amount: '50',
      method: 'CLIQ',
      paidAt: null,
      invoiceIds: null,
      reviewed: {
        paidAt: '2026-12-25',
        balance: '150.000',
        allocations: [
          { invoiceId: 11, amount: '40.000' },
          { invoiceId: 12, amount: '10.000' },
        ],
        similarReceiptNo: null,
      },
      confirmed: [],
    },
  ])
})

it('offers the receipt of the saved payment to whoever may see payments', async () => {
  await openForm()
  await userEvent.type(field(AMOUNT), '50')
  await save()
  await click('تنزيل PDF للطباعة')
  expect(asked.at(-1)).toBe('/api/payments/9/pdf')
})

it('fills in all that remains', async () => {
  answer = () => receipt('150.000', '0.000')
  await openForm()
  await click('سداد كامل')
  expect(field(AMOUNT)).toHaveValue('150.000')
  expect(after()).toHaveTextContent('0.000')
  await save()
  expect(await screen.findByText(/والمتبقي/)).toHaveTextContent('والمتبقي عليه 0.000 د.أ')
  expect(sent[0]).toMatchObject({ amount: '150.000' })
})

it('starts another payment with another key and what remains now', async () => {
  await openForm()
  await userEvent.type(field(AMOUNT), '50{Enter}')
  await reviewed()
  await confirm()
  await screen.findByText(/حُفظت الدفعة/)
  remaining = '100.000'
  await click('تسجيل دفعة أخرى')
  expect(await screen.findByLabelText(AMOUNT)).toHaveValue('')
  expect(field(AMOUNT)).toHaveFocus()
  await click('سداد كامل')
  expect(field(AMOUNT)).toHaveValue('100.000')
  await save()
  await screen.findByText(/حُفظت الدفعة/)
  expect(sent).toHaveLength(2)
  expect(sent[1].requestKey).not.toBe(sent[0].requestKey)
})

// ---- mistakes and a balance that changed

it('shows an amount that is too large before it is sent', async () => {
  await openForm()
  await userEvent.type(field(AMOUNT), '151')
  expect(field(AMOUNT)).toHaveAccessibleDescription(tooMuch('150.000'))
  expect(after()).toHaveTextContent('150.000')
  await review()
  expect(field(AMOUNT)).toHaveFocus()
  expect(sent).toEqual([])

  // A sale was saved since the page opened, and the page asks again
  await userEvent.clear(field(AMOUNT))
  await userEvent.type(field(AMOUNT), '160')
  remaining = '170.000'
  await review()
  await waitFor(() => expect(after()).toHaveTextContent('10.000'))
  expect(field(AMOUNT)).not.toHaveAttribute('aria-invalid')
  await save()
  await waitFor(() => expect(sent).toHaveLength(1))
})

it('never pays another amount when less remains than the page shows', async () => {
  await openForm()
  await click('سداد كامل')
  remaining = '110.000'
  answer = () =>
    refusal(422, 'AMOUNT_EXCEEDS_BALANCE', tooMuch('110.000'), { amount: tooMuch('110.000') })
  await save()
  expect(await screen.findByText(tooMuch('110.000'))).toBeInTheDocument()
  expect(field(AMOUNT)).toHaveValue('150.000')
  expect(field(AMOUNT)).toHaveFocus()
  await waitFor(() => expect(customerLine()).toHaveTextContent('المتبقي 110.000 د.أ'))
  answer = () => receipt('110.000', '0.000')
  await click('سداد كامل')
  await save()
  await screen.findByText(/حُفظت الدفعة/)
  expect(sent.map(({ amount }) => amount)).toEqual(['150.000', '110.000'])
  // Nothing was saved with it, so the key is still free
  expect(sent[1].requestKey).toBe(sent[0].requestKey)
})

it('needs an amount', async () => {
  await openForm()
  await review()
  expect(field(AMOUNT)).toHaveAccessibleDescription(/أدخل مبلغًا أكبر من صفر/)
  await userEvent.type(field(AMOUNT), '1')
  expect(field(AMOUNT)).not.toHaveAttribute('aria-invalid')
  expect(sent).toEqual([])
})

it('retries a lost answer with the same key', async () => {
  answer = () => Promise.reject(new TypeError('Failed to fetch'))
  await openForm()
  await userEvent.type(field(AMOUNT), '50')
  await save()
  expect(await screen.findByRole('alert')).toHaveTextContent('احفظها مرة أخرى كما هي، ولن تتكرر.')
  answer = () => receipt('50.000', '100.000')
  await confirm()
  await screen.findByText(/حُفظت الدفعة/)
  expect(sent[1]).toEqual(sent[0])
})

it('offers a new payment when the key saved something else', async () => {
  answer = () => refusal(409, 'REQUEST_KEY_USED', 'حُفظت هذه الدفعة سابقًا بالإيصال R-2095')
  await openForm()
  await userEvent.type(field(AMOUNT), '50')
  await save()
  expect(await screen.findByRole('alert')).toHaveTextContent('R-2095')
  expect(screen.queryByText(/ولن تتكرر/)).not.toBeInTheDocument()
  remaining = '90.000'
  await click('بدء دفعة جديدة')
  expect(await screen.findByLabelText(AMOUNT)).toHaveValue('')
  expect(after()).toHaveTextContent('90.000')
})

// ---- chosen invoices (BR-19)

const NONE = 'اختر فاتورة واحدة على الأقل'
const tooMuchForChosen = (most: string) =>
  `المبلغ أكبر من المتبقي على الفواتير المختارة، وهو ${most} د.أ`
const chooseMyself = () =>
  userEvent.click(screen.getByRole('radio', { name: 'أختار الفواتير بنفسي' }))
const box = (number: number) => screen.getByRole('checkbox', { name: new RegExp(`${number}`) })
const row = (number: number) =>
  screen.getByText(new RegExp(`(فاتورة|دين قديم) ${number}`)).closest('li')

it('shows how the oldest are paid first', async () => {
  invoices = [older, { ...newer, type: 'OPENING_BALANCE' }]
  await openForm()
  expect(screen.getByRole('radio', { name: 'تلقائي، الأقدم أولًا' })).toBeChecked()
  expect(screen.queryByRole('checkbox')).not.toBeInTheDocument()
  expect(row(1036)).toHaveTextContent('فاتورة 1036 15/11/2026، المتبقي 40.000')
  expect(row(1036)).not.toHaveTextContent('يُدفع منها')
  await userEvent.type(field(AMOUNT), '50')
  expect(row(1036)).toHaveTextContent('يُدفع منها 40.000 د.أ')
  expect(row(1042)).toHaveTextContent('دين قديم 1042')
  expect(row(1042)).toHaveTextContent('يُدفع منها 10.000 د.أ')
})

// TC-27
it('pays only the chosen invoice', async () => {
  await openForm()
  await userEvent.type(field(AMOUNT), '50')
  await chooseMyself()
  expect(row(1036)).not.toHaveTextContent('يُدفع منها')
  expect(after()).toHaveTextContent('150.000')
  await userEvent.click(box(1042))
  expect(row(1042)).toHaveTextContent('يُدفع منها 50.000 د.أ')
  expect(row(1036)).not.toHaveTextContent('يُدفع منها')
  expect(after()).toHaveTextContent('100.000')
  await save()
  await screen.findByText(/حُفظت الدفعة/)
  expect(sent).toEqual([expect.objectContaining({ amount: '50', invoiceIds: [12] })])
})

// TC-28
it('never takes more than what remains on the chosen', async () => {
  await openForm()
  await chooseMyself()
  await userEvent.click(box(1042))
  await userEvent.type(field(AMOUNT), '120')
  expect(field(AMOUNT)).toHaveAccessibleDescription(tooMuchForChosen('110.000'))
  await review()
  expect(sent).toEqual([])
  await click('سداد كامل')
  expect(field(AMOUNT)).toHaveValue('110.000')
  expect(after()).toHaveTextContent('40.000')
  // One more invoice raises the limit, and the typed amount stays
  await userEvent.click(box(1036))
  expect(field(AMOUNT)).toHaveValue('110.000')
  expect(row(1036)).toHaveTextContent('يُدفع منها 40.000 د.أ')
  expect(row(1042)).toHaveTextContent('يُدفع منها 70.000 د.أ')
})

it('needs one chosen invoice', async () => {
  await openForm()
  await chooseMyself()
  await click('سداد كامل')
  expect(field(AMOUNT)).toHaveValue('')
  expect(box(1036)).toHaveAccessibleDescription(NONE)
  expect(box(1036)).toHaveFocus()
  await userEvent.click(box(1036))
  expect(screen.queryByText(NONE)).not.toBeInTheDocument()
  await userEvent.click(box(1036))
  await userEvent.type(field(AMOUNT), '5')
  await review()
  expect(box(1036)).toHaveAccessibleDescription(NONE)
  expect(sent).toEqual([])
  // Back to automatic, where nothing has to be chosen
  await userEvent.click(screen.getByRole('radio', { name: 'تلقائي، الأقدم أولًا' }))
  expect(screen.queryByText(NONE)).not.toBeInTheDocument()
  await save()
  await screen.findByText(/حُفظت الدفعة/)
  expect(sent[0]).toMatchObject({ invoiceIds: null })
})

it('forgets a chosen invoice that was voided meanwhile', async () => {
  const message = 'الفاتورة 1036 ملغاة. راجع اختيارك'
  await openForm()
  await chooseMyself()
  await userEvent.click(box(1036))
  await userEvent.click(box(1042))
  await userEvent.type(field(AMOUNT), '20')
  remaining = '110.000'
  invoices = [newer]
  answer = () => refusal(422, 'VALIDATION_FAILED', 'راجع الحقول', { invoiceIds: message })
  await save()
  expect(await screen.findByText(message)).toBeInTheDocument()
  await waitFor(() => expect(screen.getAllByRole('checkbox')).toHaveLength(1))
  expect(row(1042)).toHaveTextContent('يُدفع منها 20.000 د.أ')
  answer = () => receipt('20.000', '90.000')
  await save()
  await screen.findByText(/حُفظت الدفعة/)
  expect(sent.map(({ invoiceIds }) => invoiceIds)).toEqual([[11, 12], [12]])
})

it('chooses the invoice that it was opened from', async () => {
  await openForm('/payments/new?customer=5&invoice=12')
  expect(box(1042)).toBeChecked()
  expect(box(1036)).not.toBeChecked()
  await click('سداد كامل')
  expect(field(AMOUNT)).toHaveValue('110.000')
})

it('does not pay another invoice when that one is not open', async () => {
  await openForm('/payments/new?customer=5&invoice=99')
  expect(screen.getByRole('radio', { name: 'أختار الفواتير بنفسي' })).toBeChecked()
  await userEvent.type(field(AMOUNT), '5')
  await review()
  expect(screen.getByText(NONE)).toBeInTheDocument()
  expect(sent).toEqual([])
})

it('offers no choice to whoever may not see invoices', async () => {
  user = cashier
  await openForm('/payments/new?customer=5&invoice=12')
  expect(screen.queryByText('على أي فواتير تُحسب الدفعة؟')).not.toBeInTheDocument()
  expect(after()).toHaveTextContent('150.000')
  await userEvent.type(field(AMOUNT), '5')
  await save()
  await screen.findByText(/حُفظت الدفعة/)
  expect(sent[0]).toMatchObject({ invoiceIds: null })
})

// ---- the day

it('lets an ADMIN write a past day, and shows why the server refuses it', async () => {
  const message = 'تاريخ الدفعة قبل تاريخ الفاتورة 1042، وهو 01/12/2026'
  preview = () => refusal(422, 'VALIDATION_FAILED', 'راجع الحقول', { paidAt: message })
  await openForm()
  expect(field(DATE)).toHaveValue('2026-12-25')
  expect(field(DATE)).toHaveAttribute('max', '2026-12-25')
  await userEvent.type(field(AMOUNT), '50')
  setDate('')
  await review()
  expect(field(DATE)).toHaveAccessibleDescription('اختر تاريخ الدفعة')
  setDate('2026-12-26')
  await review()
  expect(field(DATE)).toHaveAccessibleDescription('تاريخ الدفعة لا يمكن أن يكون في المستقبل')
  expect(field(DATE)).toHaveFocus()
  expect(sent).toEqual([])

  setDate('2026-11-20')
  await review()
  expect(await screen.findByText(message)).toBeInTheDocument()
  expect(field(DATE)).toHaveFocus()
  expect(previewed[0]).toMatchObject({ paidAt: '2026-11-20' })
})

it('does not take a half-typed day for today', async () => {
  await openForm()
  await userEvent.type(field(AMOUNT), '50')
  Object.defineProperty(field(DATE), 'validity', { value: { badInput: true } })
  await review()
  expect(field(DATE)).toHaveAccessibleDescription('اختر تاريخ الدفعة')
  expect(sent).toEqual([])
})

it('shows everyone else that the day is today', async () => {
  user = cashier
  await openForm()
  expect(screen.queryByLabelText(DATE)).not.toBeInTheDocument()
  expect(screen.getByText('25/12/2026، اليوم')).toBeInTheDocument()
  // Nor the pages that the user may not open
  expect(screen.queryByRole('link', { name: /^العودة/ })).not.toBeInTheDocument()
  await userEvent.type(field(AMOUNT), '50')
  await save()
  await screen.findByText(/حُفظت الدفعة/)
  expect(screen.queryByRole('link', { name: 'قائمة المدينين' })).not.toBeInTheDocument()
  expect(sent[0]).toMatchObject({ paidAt: null })
})

// ---- the customer

it.each(['/payments/new', '/payments/new?customer=abc', '/payments/new?customer=0'])(
  '%s asks for the customer first',
  async (path) => {
    user = cashier
    const router = await open(path)
    await userEvent.type(screen.getByRole('combobox', { name: 'الزبون' }), 'محمد')
    await userEvent.click(await screen.findByRole('option', { name: /محمد العلي/ }))
    expect(await screen.findByLabelText(AMOUNT)).toHaveFocus()
    expect(router.state.location.search).toBe('?customer=5')
    // The search of the invoices has no stopped customers, and needs another permission
    expect(asked).toEqual(['/api/payments/customers', '/api/payments/customers/5'])
  },
)

it('takes nothing from a customer who owes nothing', async () => {
  remaining = '0.000'
  await open()
  expect(await screen.findByText('لا يوجد دين على هذا الزبون.')).toBeInTheDocument()
  expect(screen.queryByLabelText(AMOUNT)).not.toBeInTheDocument()
  await userEvent.click(screen.getByRole('link', { name: 'اختيار زبون آخر' }))
  expect(await screen.findByRole('combobox', { name: 'الزبون' })).toBeInTheDocument()
})

it('says that a customer does not exist', async () => {
  await open('/payments/new?customer=6')
  expect(await screen.findByText('الزبون غير موجود')).toBeInTheDocument()
  expect(screen.getByRole('link', { name: 'اختيار زبون آخر' })).toBeInTheDocument()
})

it('tries again when the customer cannot be read', async () => {
  const normal = fetchMock.getMockImplementation()!
  fetchMock.mockImplementation(async (input, init) => {
    if (String(input).endsWith('/customers/5')) throw new TypeError('Failed to fetch')
    return normal(input, init)
  })
  await open()
  await screen.findByRole('alert')
  fetchMock.mockImplementation(normal)
  await click('إعادة المحاولة')
  expect(await screen.findByLabelText(AMOUNT)).toBeInTheDocument()
})

it('is closed to whoever may not take payments', async () => {
  user = { ...admin, role: 'VIEWER' }
  await open()
  expect(screen.getByText(/لا تملك صلاحية/)).toBeInTheDocument()
  expect(asked).toEqual([])
})

// ---- the review (S-28)

const changed = (now: PaymentPreview) =>
  Response.json(
    { status: 409, code: 'REVIEW_OUTDATED', detail: 'تغيّرت الأرقام', data: { preview: now } },
    { status: 409 },
  )
const withSimilar = (request: Record<string, unknown>, minutesAgo = 3) => ({
  ...previewOf(request),
  similarPayment: { receiptNo: 2094, minutesAgo },
})

it('goes back to the amount, and reviews the edited one', async () => {
  await openForm()
  await userEvent.type(field(AMOUNT), '50')
  await userEvent.click(screen.getByRole('radio', { name: 'كليك' }))
  await review()
  await reviewed()
  await click('تعديل المبلغ')
  expect(field(AMOUNT)).toHaveValue('50')
  expect(field(AMOUNT)).toHaveFocus()
  expect(screen.getByRole('radio', { name: 'كليك' })).toBeChecked()
  await userEvent.type(field(AMOUNT), '.5')
  await review()
  expect(await reviewed()).toHaveTextContent('الرصيد بعد الحفظ99.500 د.أ')
  expect(sent).toEqual([])
})

it('shows the new numbers when they changed after the review', async () => {
  await openForm()
  await userEvent.type(field(AMOUNT), '50')
  await review()
  await reviewed()
  answer = () => {
    remaining = '110.000'
    invoices = [newer]
    return changed(previewOf(previewed[0]))
  }
  await confirm()
  expect(await screen.findByRole('alert')).toHaveTextContent('تغيّرت الأرقام')
  const box = await reviewed()
  expect(box).toHaveFocus()
  expect(box).toHaveTextContent('الرصيد الآن110.000 د.أ')
  expect(box).toHaveTextContent('الرصيد بعد الحفظ60.000 د.أ')
  expect(box).toHaveTextContent('تُحسب علىفاتورة 1042: 50.000 د.أ')
  await waitFor(() => expect(customerLine()).toHaveTextContent('المتبقي 110.000 د.أ'))

  answer = () => receipt('50.000', '60.000')
  await confirm()
  await screen.findByText(/حُفظت الدفعة/)
  expect(sent[1]).toMatchObject({
    requestKey: sent[0].requestKey,
    amount: '50',
    reviewed: { balance: '110.000', allocations: [{ invoiceId: 12, amount: '50.000' }] },
  })
})

it('renews what the page says when the review has another balance', async () => {
  await openForm()
  remaining = '170.000'
  await userEvent.type(field(AMOUNT), '50')
  await review()
  expect(await reviewed()).toHaveTextContent('الرصيد الآن170.000 د.أ')
  await waitFor(() => expect(customerLine()).toHaveTextContent('المتبقي 170.000 د.أ'))
})

// BR-11
it('warns of the same amount a few minutes ago, and confirms that one', async () => {
  preview = (request) => Response.json(withSimilar(request))
  await openForm()
  await userEvent.type(field(AMOUNT), '50')
  await review()
  await reviewed()
  expect(screen.getByRole('alert')).toHaveTextContent(
    'انتبه: سُجلت دفعة 50.000 د.أ لنفس الزبون قبل 3 دقائق (R-2094). احفظ فقط إذا كانت هذه دفعة ثانية.',
  )
  await confirm()
  await screen.findByText(/حُفظت الدفعة/)
  expect(sent[0]).toMatchObject({
    reviewed: { similarReceiptNo: 2094 },
    confirmed: ['SIMILAR_PAYMENT'],
  })
})

it('asks when another user has just saved the same amount', async () => {
  await openForm()
  await userEvent.type(field(AMOUNT), '50')
  await review()
  await reviewed()
  answer = () =>
    Response.json(
      {
        status: 409,
        code: 'CONFIRMATION_REQUIRED',
        warning: 'SIMILAR_PAYMENT',
        detail: 'لم تُحفظ الدفعة',
        data: { preview: withSimilar(previewed[0], 0) },
      },
      { status: 409 },
    )
  await confirm()
  expect(await screen.findByText(/قبل أقل من دقيقة/)).toBeInTheDocument()
  expect(sent[0]).toMatchObject({ confirmed: [] })
  answer = () => receipt('50.000', '50.000')
  await confirm()
  await screen.findByText(/حُفظت الدفعة/)
  expect(sent[1]).toMatchObject({ confirmed: ['SIMILAR_PAYMENT'] })
})

it('stays in the form when the review cannot be read', async () => {
  preview = () => Promise.reject(new TypeError('Failed to fetch'))
  await openForm()
  await userEvent.type(field(AMOUNT), '50')
  await review()
  expect(await screen.findByRole('alert')).toHaveTextContent('تعذر الاتصال')
  // Nothing was sent that could have been saved
  expect(screen.queryByText(/قد تكون الدفعة حُفظت/)).not.toBeInTheDocument()
  expect(field(AMOUNT)).toHaveValue('50')
  preview = () => refusal(409, 'REQUEST_KEY_USED', 'حُفظت هذه الدفعة سابقًا بالإيصال R-2095')
  await review()
  expect(await screen.findByRole('button', { name: 'بدء دفعة جديدة' })).toBeInTheDocument()
})

it('tells no invoice to whoever may not see them', async () => {
  user = cashier
  await openForm()
  await userEvent.type(field(AMOUNT), '50')
  await review()
  expect(await reviewed()).toHaveTextContent('تُحسب علىالأقدم أولًا')
  await confirm()
  await screen.findByText(/حُفظت الدفعة/)
  expect(sent[0]).toMatchObject({ reviewed: { balance: '150.000', allocations: null } })
})
