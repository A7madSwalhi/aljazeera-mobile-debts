import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { APP_ROUTE, type CurrentUser } from '../session.ts'
import type { Customer } from './CustomerForm.tsx'
import { CustomersPage } from './CustomersPage.tsx'

const khaled: Customer = {
  id: 1,
  fullName: 'خالد النمر',
  phone: '0790000103',
  address: 'ماركا',
  active: true,
  invoiceCount: 1,
  remaining: '320.000',
}
const omar: Customer = {
  id: 7,
  fullName: 'عمر زيدان',
  phone: '0770000107',
  address: null,
  active: false,
  invoiceCount: 0,
  remaining: '0.000',
}
const hiba: Customer = { ...omar, id: 6, fullName: 'هبة ناصر', active: true }
const admin: CurrentUser = {
  id: 1,
  username: 'owner',
  fullName: 'صاحب المحل',
  role: 'ADMIN',
  mustChangePassword: false,
  permissions: [],
}

const fetchMock = vi.fn<typeof fetch>()
/** The answer to a change, and what was sent. */
let changeAnswer: () => Response | Promise<Response>
let sent: { method?: string; path: string; body: unknown }[]
/** The q and page of every list that was asked for. */
let asked: string[]
let total: number
/** As the server: the number of a new customer, and nothing after an edit. */
const savedAnswer = () =>
  sent.at(-1)?.path.endsWith('/opening-balances')
    ? Response.json({ id: 3, invoiceNo: 1003, totalAmount: '40.500' }, { status: 201 })
    : customerAnswer()
const customerAnswer = () =>
  sent.at(-1)?.method === 'POST' && sent.at(-1)?.path === '/api/customers'
    ? Response.json({ id: 9 }, { status: 201 })
    : new Response(null, { status: 204 })
let customers: Customer[]
const scrollIntoView = vi.fn()

beforeEach(() => {
  sent = []
  asked = []
  total = 2
  customers = [khaled, omar]
  changeAnswer = savedAnswer
  Element.prototype.scrollIntoView = scrollIntoView
  vi.stubGlobal('fetch', fetchMock)
  fetchMock.mockImplementation(async (input, init) => {
    const url = new URL(String(input), 'http://shop')
    if (url.pathname === '/api/auth/csrf')
      return Response.json({ headerName: 'X-CSRF-TOKEN', token: 't' })
    if (init?.method === 'GET') {
      const q = url.searchParams.get('q')!
      const page = Number(url.searchParams.get('page'))
      asked.push(`${q}|${page}`)
      const items = customers.filter((customer) => customer.fullName.includes(q))
      return Response.json({ items, page, size: 20, total: Math.min(total, items.length * 100) })
    }
    sent.push({ method: init?.method, path: url.pathname, body: JSON.parse(String(init?.body)) })
    return changeAnswer()
  })
})
afterEach(() => {
  vi.unstubAllGlobals()
  fetchMock.mockReset()
  scrollIntoView.mockReset()
})

function show(user: CurrentUser = admin) {
  const router = createMemoryRouter([
    { id: APP_ROUTE, path: '/', loader: () => user, element: <CustomersPage title="الزبائن" /> },
  ])
  render(<RouterProvider router={router} />)
}
async function open(user?: CurrentUser) {
  show(user)
  await screen.findByRole('row', { name: /خالد/ })
}

const button = (name: string) => screen.getByRole('button', { name })
const click = (name: string) => userEvent.click(button(name))
const field = (label: string) => screen.getByLabelText(label)
const save = () => click('حفظ الزبون')
const DUPLICATE = 'هذا الرقم مسجل باسم خالد النمر. إذا كان الرقم مشتركًا، احفظ للمتابعة.'
const warnOnce = () => {
  changeAnswer = () => {
    changeAnswer = savedAnswer
    const problem = {
      code: 'CONFIRMATION_REQUIRED',
      detail: DUPLICATE,
      warning: 'DUPLICATE_PHONE',
    }
    return Response.json(problem, { status: 409 })
  }
}
async function fillNew() {
  await click('إضافة زبون')
  await userEvent.type(field('اسم الزبون'), ' أحمد النمر ')
  await userEvent.type(field('رقم الهاتف'), '٠٧٩ ٠٠٠ ٠١٠٣')
}

it('lists the customers with their invoices and what they owe', async () => {
  await open()
  const cells = (name: RegExp) =>
    within(screen.getByRole('row', { name }))
      .getAllByRole('cell')
      .slice(0, 4)
      .map((cell) => cell.textContent)
  expect(cells(/خالد/)).toEqual(['079 000 0103', '1', '320.000', 'فعال'])
  expect(cells(/عمر/)).toEqual(['077 000 0107', '0', '0.000', 'موقوف'])
  expect(screen.getByText('ماركا')).toBeInTheDocument()
  expect(screen.getByRole('status')).toHaveTextContent('عدد النتائج: 2')
  expect(screen.queryByRole('navigation', { name: 'الصفحات' })).not.toBeInTheDocument()
})

it('searches once after the typing stops', async () => {
  await open()
  await userEvent.type(field('بحث في الزبائن'), 'عمر')
  await waitFor(() => expect(screen.queryByRole('row', { name: /خالد/ })).not.toBeInTheDocument())
  expect(screen.getByRole('row', { name: /عمر/ })).toBeInTheDocument()
  expect(asked).toEqual(['|0', 'عمر|0'])

  await userEvent.type(field('بحث في الزبائن'), ' علي')
  expect(await screen.findByText('لا يوجد زبون مطابق.')).toBeInTheDocument()
})

it('says so when there are no customers yet', async () => {
  fetchMock.mockResolvedValueOnce(Response.json({ items: [], page: 0, size: 20, total: 0 }))
  show()
  expect(await screen.findByText('لا يوجد زبائن بعد.')).toBeInTheDocument()
})

it('opens the next page of the same search, and a new search from the first page', async () => {
  total = 45
  await open()
  await userEvent.type(field('بحث في الزبائن'), 'ر')
  await waitFor(() => expect(asked).toHaveLength(2))
  await screen.findByText('من 1 إلى 20، المجموع 45')
  await click('التالي')
  expect(await screen.findByText('من 21 إلى 40، المجموع 45')).toBeInTheDocument()
  expect(scrollIntoView).toHaveBeenCalledOnce()
  await userEvent.type(field('بحث في الزبائن'), ' ')
  await userEvent.clear(field('بحث في الزبائن'))
  await screen.findByText('من 1 إلى 20، المجموع 45')
  expect(asked).toEqual(['|0', 'ر|0', 'ر|1', '|0'])
})

it('adds a customer, then says so and shows the whole list again', async () => {
  await open()
  await userEvent.type(field('بحث في الزبائن'), 'خالد')
  await waitFor(() => expect(asked).toHaveLength(2))
  await fillNew()
  expect(screen.getByRole('heading', { name: 'زبون جديد' })).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'إضافة زبون' })).not.toBeInTheDocument()
  expect(field('رقم الهاتف')).toHaveValue('079 000 0103')
  await userEvent.type(field('العنوان (اختياري)'), 'ماركا')
  await save()

  const message = await screen.findByText('أُضيف أحمد النمر')
  expect(message.closest('[tabindex]')).toHaveFocus()
  expect(sent).toEqual([
    {
      method: 'POST',
      path: '/api/customers',
      body: { fullName: 'أحمد النمر', phone: '0790000103', address: 'ماركا', confirmed: [] },
    },
  ])
  await waitFor(() => expect(asked).toEqual(['|0', 'خالد|0', '|0']))
  expect(field('بحث في الزبائن')).toHaveValue('')
  expect(screen.queryByRole('heading', { name: 'زبون جديد' })).not.toBeInTheDocument()
})

it('edits a customer', async () => {
  await open()
  await click('تعديل خالد النمر')
  expect(screen.getByRole('heading', { name: 'تعديل بيانات الزبون' })).toBeInTheDocument()
  expect(field('اسم الزبون')).toHaveFocus()
  expect(field('رقم الهاتف')).toHaveValue('0790000103')
  await userEvent.clear(field('العنوان (اختياري)'))
  await save()
  expect(await screen.findByText('حُفظ تعديل خالد النمر')).toBeInTheDocument()
  expect(sent).toEqual([
    {
      method: 'PUT',
      path: '/api/customers/1',
      body: { fullName: 'خالد النمر', phone: '0790000103', address: null, confirmed: [] },
    },
  ])
})

it('asks before it saves a repeated phone', async () => {
  warnOnce()
  await open()
  await fillNew()
  await save()
  const warning = await screen.findByText(DUPLICATE)
  expect(warning.closest('[tabindex]')).toHaveFocus()
  // Enter on the warning accepts nothing
  await userEvent.keyboard('{Enter}')
  expect(sent).toHaveLength(1)

  await click('حفظ رغم التكرار')
  expect(await screen.findByText('أُضيف أحمد النمر')).toBeInTheDocument()
  expect(sent.map(({ body }) => (body as { confirmed: string[] }).confirmed)).toEqual([
    [],
    ['DUPLICATE_PHONE'],
  ])
})

it('asks again after the phone changes', async () => {
  warnOnce()
  await open()
  await fillNew()
  await save()
  await screen.findByText(DUPLICATE)
  await userEvent.type(field('رقم الهاتف'), '{Backspace}4')
  expect(screen.queryByText(DUPLICATE)).not.toBeInTheDocument()
  await save()
  await waitFor(() => expect(sent).toHaveLength(2))
  expect(sent[1].body).toMatchObject({ phone: '0790000104', confirmed: [] })
})

it('does not accept the warning with the second half of a double click', async () => {
  warnOnce()
  await open()
  await fillNew()
  await save()
  // The answer arrives between the two clicks
  await screen.findByText(DUPLICATE)
  fireEvent.click(button('حفظ رغم التكرار'), { detail: 2 })
  await act(async () => {})
  expect(sent).toHaveLength(1)
  expect(screen.getByText(DUPLICATE)).toBeInTheDocument()
})

it('shows the mistakes before sending', async () => {
  await open()
  await click('إضافة زبون')
  await save()
  expect(field('اسم الزبون')).toHaveFocus()
  expect(field('اسم الزبون')).toHaveAccessibleDescription('اكتب اسم الزبون')
  expect(field('رقم الهاتف')).toHaveAccessibleDescription(
    'أدخل رقم هاتف من 10 أرقام يبدأ بـ 077 أو 078 أو 079',
  )
  expect(sent).toEqual([])
})

it.each([
  ['VALIDATION_FAILED', { phone: 'رقم غير صحيح' }, 'رقم غير صحيح'],
  ['CUSTOMER_NOT_FOUND', {}, 'الزبون غير موجود'],
])('keeps the form when the server refuses: %s', async (code, errors, shown) => {
  changeAnswer = () => Response.json({ code, detail: 'الزبون غير موجود', errors }, { status: 422 })
  await open()
  await click('تعديل عمر زيدان')
  await save()
  expect(await screen.findByRole('alert')).toHaveTextContent(shown)
  expect(field('اسم الزبون')).toHaveValue('عمر زيدان')
  expect(button('حفظ الزبون')).not.toHaveAttribute('aria-busy')
})

it('saves once for two clicks', async () => {
  let answer: (response: Response) => void = () => {}
  changeAnswer = () => new Promise((resolve) => (answer = resolve))
  await open()
  await click('تعديل عمر زيدان')
  await save()
  await save()
  await waitFor(() => expect(sent).toHaveLength(1))
  answer(new Response(null, { status: 204 }))
  expect(await screen.findByText('حُفظ تعديل عمر زيدان')).toBeInTheDocument()
  expect(sent).toHaveLength(1)
})

it.each(['إضافة زبون', 'تعديل عمر زيدان'])('goes back to the button: %s', async (name) => {
  await open()
  await click(name)
  await click('رجوع')
  expect(button(name)).toHaveFocus()
  expect(sent).toEqual([])
})

async function editHiba() {
  customers = [khaled, hiba, omar]
  await open()
  await click('تعديل هبة ناصر')
}

it('deactivates a customer after a question inside the form', async () => {
  await editHiba()
  expect(button('إيقاف الزبون')).toHaveAccessibleDescription(
    'الزبون الموقوف لا تُسجل له فواتير جديدة، وحسابه القديم يبقى محفوظًا.',
  )
  await click('إيقاف الزبون')
  expect(screen.getByText('متأكد من إيقاف هبة ناصر؟')).toHaveFocus()
  // A second Enter answers nothing
  await userEvent.keyboard('{Enter}')
  expect(sent).toEqual([])

  customers = [khaled, { ...hiba, active: false }, omar]
  await click('نعم، أوقفه')
  const message = await screen.findByText('أُوقف هبة ناصر')
  expect(message.closest('[tabindex]')).toHaveFocus()
  expect(sent).toEqual([
    { method: 'POST', path: '/api/customers/6/status', body: { active: false } },
  ])
  expect(screen.queryByRole('heading', { name: 'تعديل بيانات الزبون' })).not.toBeInTheDocument()
  await waitFor(() => expect(screen.getByRole('row', { name: /هبة/ })).toHaveTextContent('موقوف'))
})

it('activates a customer after a question', async () => {
  await open()
  await click('تعديل عمر زيدان')
  expect(screen.getByText('الزبون موقوف حاليًا.')).toBeInTheDocument()
  await click('تفعيل الزبون')
  expect(screen.getByText('متأكد من تفعيل عمر زيدان؟')).toHaveFocus()
  await click('نعم، فعّله')
  expect(await screen.findByText('فُعّل عمر زيدان')).toBeInTheDocument()
  expect(sent[0].body).toEqual({ active: true })
})

it('stays on the same search after a change of status', async () => {
  customers = [khaled, hiba, omar]
  await open()
  await userEvent.type(field('بحث في الزبائن'), 'هبة')
  await waitFor(() => expect(asked).toHaveLength(2))
  await click('تعديل هبة ناصر')
  await click('إيقاف الزبون')
  await click('نعم، أوقفه')
  await waitFor(() => expect(asked).toEqual(['|0', 'هبة|0', 'هبة|0']))
  expect(field('بحث في الزبائن')).toHaveValue('هبة')
})

it('changes nothing after "no" and goes back to the button', async () => {
  await editHiba()
  await click('إيقاف الزبون')
  await click('لا')
  expect(button('إيقاف الزبون')).toHaveFocus()
  expect(screen.queryByText('متأكد من إيقاف هبة ناصر؟')).not.toBeInTheDocument()
  expect(sent).toEqual([])
})

it('does not answer with the second half of a double click', async () => {
  await editHiba()
  await click('إيقاف الزبون')
  fireEvent.click(button('نعم، أوقفه'), { detail: 2 })
  fireEvent.click(button('لا'), { detail: 2 })
  await act(async () => {})
  expect(sent).toEqual([])
  expect(screen.getByText('متأكد من إيقاف هبة ناصر؟')).toBeInTheDocument()
})

it('sends one change for two clicks, and no save beside it', async () => {
  let answer: (response: Response) => void = () => {}
  changeAnswer = () => new Promise((resolve) => (answer = resolve))
  await editHiba()
  await click('إيقاف الزبون')
  await click('نعم، أوقفه')
  await click('نعم، أوقفه')
  await save()
  await userEvent.type(field('اسم الزبون'), '{Enter}')
  await waitFor(() => expect(sent).toHaveLength(1))
  answer(new Response(null, { status: 204 }))
  expect(await screen.findByText('أُوقف هبة ناصر')).toBeInTheDocument()
  expect(sent).toHaveLength(1)
})

it.each(['320.000', '0.001'])('does not offer to deactivate who owes %s', async (remaining) => {
  customers = [{ ...khaled, remaining }]
  await open()
  await click('تعديل خالد النمر')
  expect(button('إيقاف الزبون')).toBeDisabled()
  expect(button('إيقاف الزبون')).toHaveAccessibleDescription(
    `لا يمكن إيقافه لأن عليه ${remaining} د.أ.`,
  )
})

it('shows the refusal of the server and loads the list again', async () => {
  const detail = 'لا يمكن إيقاف هبة ناصر لأن عليه 5.000 د.أ'
  changeAnswer = () => Response.json({ code: 'CUSTOMER_HAS_BALANCE', detail }, { status: 422 })
  await editHiba()
  await userEvent.type(field('العنوان (اختياري)'), 'صويلح')
  await click('إيقاف الزبون')
  await click('نعم، أوقفه')
  const alert = await screen.findByRole('alert')
  expect(alert).toHaveTextContent(detail)
  expect(alert.closest('[tabindex]')).toHaveFocus()
  expect(field('العنوان (اختياري)')).toHaveValue('صويلح')
  await waitFor(() => expect(asked).toHaveLength(2))
  await click('إيقاف الزبون')
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
})

it('has no button for the status in the table or for a new customer', async () => {
  await open()
  await click('إضافة زبون')
  expect(screen.queryByRole('button', { name: /إيقاف|تفعيل/ })).not.toBeInTheDocument()
})

it.each([
  ['a VIEWER', { ...admin, role: 'VIEWER' }, false, false],
  ['only adding', custom('CUSTOMERS:create'), true, false],
  ['only editing', custom('CUSTOMERS:edit'), false, true],
] as const)('shows only the allowed buttons: %s', async (_, user, add, edit) => {
  await open(user)
  expect(screen.queryAllByRole('button', { name: 'إضافة زبون' })).toHaveLength(add ? 1 : 0)
  expect(screen.queryAllByRole('button', { name: /^تعديل/ })).toHaveLength(edit ? 2 : 0)
  expect(screen.queryAllByRole('columnheader', { name: 'الإجراء' })).toHaveLength(edit ? 1 : 0)
})

function custom(permission: string): CurrentUser {
  return { ...admin, role: 'CUSTOM', permissions: ['CUSTOMERS:view', permission] }
}

// ---- old debts

const KEY = expect.stringMatching(/^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/)
const DEBT = 'دين قديم من الدفتر (اختياري)'
const DEBT_DATE = 'تاريخ الدين القديم'
const NOTE = 'ملاحظة (اختياري)'
const setDate = (label: string, value: string) =>
  fireEvent.change(field(label), { target: { value } })
const keys = () =>
  sent.map(({ body }) => {
    const { requestKey, openingBalance } = body as Record<string, { requestKey: string }>
    return requestKey ?? openingBalance.requestKey
  })

it('adds a customer with an old debt in one request', async () => {
  await open()
  await fillNew()
  await userEvent.type(field(DEBT), '٤٠٫٥')
  setDate(DEBT_DATE, '2025-03-10')
  await userEvent.type(field(NOTE), ' صفحة 12 ')
  await save()
  expect(await screen.findByText('أُضيف أحمد النمر')).toBeInTheDocument()
  expect(sent).toEqual([
    {
      method: 'POST',
      path: '/api/customers',
      body: {
        fullName: 'أحمد النمر',
        phone: '0790000103',
        address: null,
        confirmed: [],
        openingBalance: { requestKey: KEY, amount: '40.5', date: '2025-03-10', notes: 'صفحة 12' },
      },
    },
  ])
})

it('checks the old debt of a new customer before sending', async () => {
  await open()
  await fillNew()
  setDate(DEBT_DATE, '2025-03-10')
  await save()
  expect(field(DEBT)).toHaveFocus()
  const missing = 'أدخل مبلغ الدين القديم، أو امسح تاريخه وملاحظته'
  expect(field(DEBT)).toHaveAccessibleDescription(missing)
  setDate(DEBT_DATE, '')
  await userEvent.type(field(NOTE), 'صفحة 12')
  await save()
  expect(field(DEBT)).toHaveAccessibleDescription(missing)
  await userEvent.type(field(DEBT), '40')
  setDate(DEBT_DATE, '')
  await save()
  expect(field(DEBT_DATE)).toHaveFocus()
  expect(field(DEBT_DATE)).toHaveAccessibleDescription('اختر تاريخ الدين')
  expect(sent).toEqual([])
})

it('keeps the key of a new customer with a debt over a warning and a lost answer', async () => {
  warnOnce()
  await open()
  await fillNew()
  await userEvent.type(field(DEBT), '40')
  setDate(DEBT_DATE, '2025-03-10')
  await save()
  await screen.findByText(DUPLICATE)
  changeAnswer = () => Promise.reject(new TypeError('Failed to fetch'))
  await click('حفظ رغم التكرار')
  expect(await screen.findByText(/ولن يتكرر شيء/)).toBeInTheDocument()
  changeAnswer = savedAnswer
  await click('حفظ رغم التكرار')
  expect(await screen.findByText('أُضيف أحمد النمر')).toBeInTheDocument()
  expect(sent).toHaveLength(3)
  expect(new Set(keys()).size).toBe(1)
})

it('does not ask for a note', async () => {
  await open()
  await fillNew()
  await userEvent.type(field(DEBT), '40')
  setDate(DEBT_DATE, '2025-03-10')
  await save()
  expect(await screen.findByText('أُضيف أحمد النمر')).toBeInTheDocument()
  expect(sent[0].body).toMatchObject({ openingBalance: { notes: null } })
})

it.each([
  [DEBT_DATE, { 'openingBalance.date': 'تاريخ الدين لا يمكن أن يكون في المستقبل' }],
  [NOTE, { 'openingBalance.notes': 'الملاحظة 500 حرف على الأكثر' }],
])('shows the refusal of the server under its field: %s', async (label, errors) => {
  changeAnswer = () =>
    Response.json({ code: 'VALIDATION_FAILED', detail: 'x', errors }, { status: 422 })
  await open()
  await fillNew()
  await userEvent.type(field(DEBT), '40')
  setDate(DEBT_DATE, '2025-03-10')
  await save()
  await waitFor(() => expect(field(label)).toHaveFocus())
  expect(field(label)).toHaveAccessibleDescription(Object.values(errors)[0])
  expect(screen.queryByText('x')).not.toBeInTheDocument()
})

it('adds an old debt to a customer and stays on the same search', async () => {
  await open()
  await userEvent.type(field('بحث في الزبائن'), 'خالد')
  await waitFor(() => expect(asked).toHaveLength(2))
  await click('دين قديم على خالد النمر')
  expect(screen.getByRole('heading', { name: 'دين قديم من الدفتر' })).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'إضافة زبون' })).not.toBeInTheDocument()
  expect(field('المبلغ المتبقي (د.أ)')).toHaveFocus()
  await userEvent.type(field('المبلغ المتبقي (د.أ)'), '٤٠٫٥')
  setDate('تاريخ الدين', '2025-03-10')
  await userEvent.type(field('ملاحظة (اختياري)'), ' صفحة 12 ')
  await click('حفظ الدين القديم')

  const message = await screen.findByText(
    'أُضيف دين قديم بقيمة 40.500 د.أ بتاريخ 10/03/2025 إلى حساب خالد النمر',
  )
  expect(message.closest('[tabindex]')).toHaveFocus()
  expect(sent).toEqual([
    {
      method: 'POST',
      path: '/api/customers/1/opening-balances',
      body: { requestKey: KEY, amount: '40.5', date: '2025-03-10', notes: 'صفحة 12' },
    },
  ])
  await waitFor(() => expect(asked).toEqual(['|0', 'خالد|0', 'خالد|0']))
})

it('shows the mistakes of an old debt before sending', async () => {
  await open()
  await click('دين قديم على خالد النمر')
  await click('حفظ الدين القديم')
  expect(field('المبلغ المتبقي (د.أ)')).toHaveFocus()
  expect(field('المبلغ المتبقي (د.أ)')).toHaveAccessibleDescription(/أكبر من صفر/)
  expect(field('تاريخ الدين')).toHaveAccessibleDescription('اختر تاريخ الدين')
  expect(sent).toEqual([])
})

it('offers a stopped customer an old debt, and shows the refusal under the date', async () => {
  const date = 'هذا الزبون موقوف. اختر تاريخًا قبل اليوم، أو فعّله أولًا'
  changeAnswer = () =>
    Response.json({ code: 'VALIDATION_FAILED', detail: 'x', errors: { date } }, { status: 422 })
  await open()
  await click('دين قديم على عمر زيدان')
  await userEvent.type(field('المبلغ المتبقي (د.أ)'), '40.5')
  setDate('تاريخ الدين', '2025-03-10')
  await click('حفظ الدين القديم')
  await waitFor(() => expect(field('تاريخ الدين')).toHaveFocus())
  expect(field('تاريخ الدين')).toHaveAccessibleDescription(date)
  expect(field('المبلغ المتبقي (د.أ)')).toHaveValue('40.5')

  changeAnswer = savedAnswer
  await click('حفظ الدين القديم')
  expect(await screen.findByText(/إلى حساب عمر زيدان/)).toBeInTheDocument()
})

it('saves an old debt once for two clicks, and with the same key after a lost answer', async () => {
  let fail: (error: Error) => void = () => {}
  changeAnswer = () => new Promise((_, reject) => (fail = reject))
  await open()
  await click('دين قديم على خالد النمر')
  await userEvent.type(field('المبلغ المتبقي (د.أ)'), '40')
  setDate('تاريخ الدين', '2025-03-10')
  await click('حفظ الدين القديم')
  await click('حفظ الدين القديم')
  await waitFor(() => expect(sent).toHaveLength(1))
  fail(new TypeError('Failed to fetch'))
  expect(await screen.findByText(/احفظه مرة أخرى كما هو، ولن يتكرر/)).toBeInTheDocument()
  changeAnswer = savedAnswer
  await click('حفظ الدين القديم')
  expect(await screen.findByText(/أُضيف دين قديم/)).toBeInTheDocument()
  expect(sent).toHaveLength(2)
  expect(new Set(keys()).size).toBe(1)
})

it('goes back from an old debt to its button and loads the list again', async () => {
  await open()
  await click('دين قديم على خالد النمر')
  await click('رجوع')
  expect(button('دين قديم على خالد النمر')).toHaveFocus()
  await waitFor(() => expect(asked).toHaveLength(2))
})

it('hides the old debts from everyone but an ADMIN', async () => {
  await open({
    ...admin,
    role: 'CUSTOM',
    permissions: ['CUSTOMERS:view', 'CUSTOMERS:create', 'CUSTOMERS:edit', 'INVOICES:create'],
  })
  expect(screen.queryByRole('button', { name: /دين قديم/ })).not.toBeInTheDocument()
  await click('إضافة زبون')
  expect(screen.queryByLabelText(DEBT)).not.toBeInTheDocument()
  expect(screen.queryByLabelText(DEBT_DATE)).not.toBeInTheDocument()
  expect(screen.queryByLabelText(NOTE)).not.toBeInTheDocument()
})

it('has no old debt in the form that edits a customer', async () => {
  await open()
  await click('تعديل خالد النمر')
  expect(screen.queryByLabelText(DEBT)).not.toBeInTheDocument()
})

it('offers to load the list again', async () => {
  fetchMock.mockRejectedValueOnce(new TypeError('Failed to fetch'))
  show()
  expect(await screen.findByRole('alert')).toHaveTextContent('تعذر الاتصال بالنظام')
  await click('إعادة المحاولة')
  expect(await screen.findByRole('row', { name: /خالد/ })).toBeInTheDocument()
})
