import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createRoutes } from '../routes.tsx'
import { sectionGroups } from '../sections.ts'
import type { CurrentUser } from '../session.ts'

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

const fetchMock = vi.fn<typeof fetch>()
const refusal = (status: number, code: string, detail: string, errors = {}) =>
  Response.json({ status, code, detail, errors }, { status })
const tooMuch = (remaining: string) => `المبلغ أكبر من المتبقي على الزبون، وهو ${remaining} د.أ`
const receipt = (amount: string, customerBalance: string) =>
  Response.json({ id: 9, receiptNo: 2096, amount, customerBalance }, { status: 201 })

let user: CurrentUser
/** What the customer owes on the server now. */
let remaining: string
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
  answer = () => receipt('50.000', '100.000')
  sent = []
  asked = []
  Element.prototype.scrollIntoView = () => {}
  vi.stubGlobal('fetch', fetchMock)
  fetchMock.mockImplementation(async (input, init) => {
    const { pathname } = new URL(String(input), 'http://shop')
    if (pathname === '/api/auth/me') return Response.json(user)
    if (pathname === '/api/auth/csrf')
      return Response.json({ headerName: 'X-CSRF-TOKEN', token: 't' })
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
      return Response.json({ id: 5, fullName: 'محمد العلي', remaining })
    return refusal(404, 'CUSTOMER_NOT_FOUND', 'الزبون غير موجود')
  })
})
afterEach(() => {
  vi.useRealTimers()
  vi.unstubAllGlobals()
  fetchMock.mockReset()
})

async function open(path = '/payments/new?customer=5') {
  const router = createMemoryRouter(createRoutes(sectionGroups), { initialEntries: [path] })
  render(<RouterProvider router={router} />)
  await screen.findByRole('heading', { level: 1 })
  return router
}
async function openForm() {
  const router = await open()
  await screen.findByLabelText(AMOUNT)
  return router
}

const AMOUNT = 'المبلغ المدفوع (د.أ)'
const DATE = 'تاريخ الدفعة'
const field = (label: string) => screen.getByLabelText<HTMLInputElement>(label)
const click = (name: string) => userEvent.click(screen.getByRole('button', { name }))
const save = () => click('حفظ الدفعة')
const setDate = (date: string) => fireEvent.change(field(DATE), { target: { value: date } })
const after = () => screen.getByText('الرصيد بعد الدفعة').parentElement
const KEY = expect.stringMatching(/^[\da-f-]{36}$/)

// ---- saving

it('saves the typed amount once and shows the receipt', async () => {
  await openForm()
  expect(screen.getByRole('heading', { level: 1 })).toHaveTextContent('تسجيل دفعة')
  expect(screen.getByText(/، المتبقي/)).toHaveTextContent('محمد العلي، المتبقي 150.000 د.أ')
  expect(field(AMOUNT)).toHaveFocus()
  expect(after()).toHaveTextContent('150.000')

  await userEvent.type(field(AMOUNT), '٥٠')
  expect(after()).toHaveTextContent('100.000')
  await userEvent.click(screen.getByRole('radio', { name: 'كليك' }))
  await userEvent.dblClick(screen.getByRole('button', { name: 'حفظ الدفعة' }))

  const message = (await screen.findByText(/حُفظت الدفعة/)).closest('[role=status]')
  expect(message).toHaveFocus()
  expect(message).toHaveTextContent('حُفظت الدفعة، إيصال R-2096')
  expect(message).toHaveTextContent('دفع محمد العلي 50.000 د.أ، والمتبقي عليه 100.000 د.أ.')
  expect(screen.getByText(/، المتبقي/)).toHaveTextContent('100.000')
  expect(screen.getByRole('link', { name: 'قائمة المدينين' })).toHaveAttribute('href', '/')
  expect(sent).toEqual([
    { requestKey: KEY, customerId: 5, amount: '50', method: 'CLIQ', paidAt: null },
  ])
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
  await save()
  expect(field(AMOUNT)).toHaveFocus()
  expect(sent).toEqual([])

  // A sale was saved since the page opened, and the page asks again
  await userEvent.clear(field(AMOUNT))
  await userEvent.type(field(AMOUNT), '160')
  remaining = '170.000'
  await save()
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
  await waitFor(() =>
    expect(screen.getByText(/، المتبقي/)).toHaveTextContent('المتبقي 110.000 د.أ'),
  )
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
  await save()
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
  await save()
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

// ---- the day

it('lets an ADMIN write a past day, and shows why the server refuses it', async () => {
  const message = 'تاريخ الدفعة قبل تاريخ الفاتورة 1042، وهو 01/12/2026'
  answer = () => refusal(422, 'VALIDATION_FAILED', 'راجع الحقول', { paidAt: message })
  await openForm()
  expect(field(DATE)).toHaveValue('2026-12-25')
  expect(field(DATE)).toHaveAttribute('max', '2026-12-25')
  await userEvent.type(field(AMOUNT), '50')
  setDate('')
  await save()
  expect(field(DATE)).toHaveAccessibleDescription('اختر تاريخ الدفعة')
  setDate('2026-12-26')
  await save()
  expect(field(DATE)).toHaveAccessibleDescription('تاريخ الدفعة لا يمكن أن يكون في المستقبل')
  expect(field(DATE)).toHaveFocus()
  expect(sent).toEqual([])

  setDate('2026-11-20')
  await save()
  expect(await screen.findByText(message)).toBeInTheDocument()
  expect(field(DATE)).toHaveFocus()
  expect(sent[0]).toMatchObject({ paidAt: '2026-11-20' })
})

it('does not take a half-typed day for today', async () => {
  await openForm()
  await userEvent.type(field(AMOUNT), '50')
  Object.defineProperty(field(DATE), 'validity', { value: { badInput: true } })
  await save()
  expect(field(DATE)).toHaveAccessibleDescription('اختر تاريخ الدفعة')
  expect(sent).toEqual([])
})

it('shows everyone else that the day is today', async () => {
  user = cashier
  await openForm()
  expect(screen.queryByLabelText(DATE)).not.toBeInTheDocument()
  expect(screen.getByText('25/12/2026، اليوم')).toBeInTheDocument()
  // Nor the pages that the user may not open
  expect(screen.queryByRole('link', { name: 'العودة إلى الزبائن' })).not.toBeInTheDocument()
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
