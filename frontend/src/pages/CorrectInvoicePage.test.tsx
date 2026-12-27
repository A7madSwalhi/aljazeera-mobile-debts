import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createRoutes } from '../routes.tsx'
import { sectionGroups } from '../sections.ts'
import type { CurrentUser } from '../session.ts'
import type { Invoice } from './use-invoice.ts'

const admin: CurrentUser = {
  id: 1,
  username: 'owner',
  fullName: 'صاحب المحل',
  role: 'ADMIN',
  mustChangePassword: false,
  permissions: [],
}
const editor: CurrentUser = {
  ...admin,
  role: 'CUSTOM',
  permissions: ['INVOICES:view', 'INVOICES:edit'],
}

const item = {
  id: 1,
  productId: 26,
  description: 'شاحن سريع',
  category: null,
  quantity: 2,
  unitPrice: '23.000',
  listPrice: '23.000',
  discount: null,
  lineTotal: '46.000',
}
const wrong: Invoice = {
  id: 36,
  invoiceNo: 1036,
  type: 'SALE',
  status: 'UNPAID',
  customerId: 5,
  customerName: 'محمد العلي',
  invoiceDate: '2026-12-26',
  dueDate: '2027-01-25',
  notes: null,
  totalAmount: '58.000',
  paid: '0.000',
  remaining: '58.000',
  discountTotal: null,
  items: [
    item,
    {
      ...item,
      id: 2,
      productId: 230,
      description: 'سماعات',
      quantity: 1,
      unitPrice: '12.000',
      listPrice: '12.000',
      lineTotal: '12.000',
    },
  ],
  payments: [],
  voidedPayments: [],
  voided: null,
  replaces: null,
}
const saved = { id: 40, invoiceNo: 1040, totalAmount: '40.000' }

type Body = {
  reason: string
  replacement: { requestKey: string; items: Record<string, unknown>[] } & Record<string, unknown>
}

const fetchMock = vi.fn<typeof fetch>()
let user: CurrentUser
let answer: () => Response
let sent: Body[]

beforeEach(() => {
  vi.useFakeTimers({ now: new Date('2026-12-26T08:00:00Z'), toFake: ['Date'] })
  sent = []
  answer = () => Response.json(saved, { status: 201 })
  vi.stubGlobal('fetch', fetchMock)
})
afterEach(() => {
  vi.useRealTimers()
  vi.unstubAllGlobals()
  fetchMock.mockReset()
})

async function open(invoice: Invoice | (() => Response), as = admin) {
  user = as
  fetchMock.mockImplementation(async (input, init) => {
    const path = String(input)
    if (path === '/api/checks')
      return Response.json({
        books: { checkedAt: '2026-12-27T06:00:00Z', failed: false, differences: [] },
        clock: { now: new Date().toISOString(), lastOperationAt: null, behind: false },
      })
    if (path === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 't' })
    if (path === '/api/invoices/36/correct') {
      sent.push(JSON.parse(String(init?.body)))
      return answer()
    }
    if (path === '/api/invoices/36')
      return typeof invoice === 'function' ? invoice() : Response.json(invoice)
    return Response.json(user)
  })
  const router = createMemoryRouter(createRoutes(sectionGroups), {
    initialEntries: ['/invoices/36/correct'],
  })
  render(<RouterProvider router={router} />)
  await screen.findByRole('heading', { level: 1 })
  return router
}

const click = (name: string) => userEvent.click(screen.getByRole('button', { name }))
const field = (label: string | RegExp) => screen.getByLabelText<HTMLInputElement>(label)
async function retype(label: string, text: string) {
  await userEvent.clear(field(label))
  await userEvent.type(field(label), text)
}
const ready = () => screen.findByRole('heading', { name: 'تصحيح الفاتورة 1036' })
const problem =
  (status: number, code: string, detail: string, errors = {}) =>
  () =>
    Response.json({ status, code, detail, errors }, { status })

it('opens filled with the wrong invoice, and replaces it', async () => {
  const router = await open(wrong)
  await ready()
  expect(screen.getByText('محمد العلي')).toBeInTheDocument()
  expect(screen.queryByRole('combobox', { name: 'الزبون' })).not.toBeInTheDocument()
  expect(screen.getByText('26/12/2026، اليوم')).toBeInTheDocument()
  expect(field(/تاريخ الاستحقاق/)).toHaveValue('2027-01-25')
  expect(field('كمية شاحن سريع')).toHaveValue('2')
  expect(field('سعر شاحن سريع')).toHaveValue('23.000')

  await userEvent.click(screen.getByRole('button', { name: 'إزالة سماعات' }))
  await retype('سعر شاحن سريع', '20')
  await userEvent.type(field('سبب التصحيح'), ' سعر  خاطئ ')
  await click('مراجعة الفاتورة')
  expect(screen.getByRole('group', { name: 'تأكد من التصحيح قبل الحفظ' }).textContent).toContain(
    'تُلغى الفاتورة 1036 ومجموعها 58.000 د.أ، وتُسجل بدلها هذه الفاتورة. السبب: سعر خاطئ',
  )
  expect(sent).toEqual([])
  // Another price than the original one is a question of its own (BR-18)
  expect(screen.getByRole('alert')).toHaveTextContent('خصم 3.000 د.أ للقطعة')
  await click('نعم، احفظ بهذا السعر')

  const message = await screen.findByRole('status')
  expect(message).toHaveTextContent(
    'أُلغيت الفاتورة 1036 وسُجلت بدلها الفاتورة 1040 للزبون محمد العلي بقيمة 40.000 د.أ.',
  )
  await waitFor(() => expect(message).toHaveFocus())
  expect(screen.getByRole('link', { name: 'فتح الفاتورة 1040' })).toHaveAttribute(
    'href',
    '/invoices/40',
  )
  expect(router.state.location.pathname).toBe('/invoices/36/correct')
  expect(sent).toHaveLength(1)
  expect(sent[0].reason).toBe('سعر خاطئ')
  expect(sent[0].replacement).toMatchObject({
    requestKey: expect.stringMatching(/^[0-9a-f-]{36}$/),
    customerId: 5,
    dueDate: '2027-01-25',
    items: [{ productId: 26, quantity: 2, unitPrice: '20', listPrice: '23.000' }],
    confirmed: ['PRICE_DIFFERS'],
  })
})

it('needs a reason, and stops at every other mistake too', async () => {
  await open(wrong)
  await ready()
  await retype('كمية سماعات', '0')
  await click('مراجعة الفاتورة')
  expect(field('سبب التصحيح')).toHaveAccessibleDescription('اكتب السبب')
  expect(field('سبب التصحيح')).toHaveFocus()
  expect(field('كمية سماعات')).toHaveAccessibleDescription('أدخل كمية صحيحة أكبر من صفر')
})

it('keeps the day of an older sale', async () => {
  await open({ ...wrong, invoiceDate: '2026-12-01', dueDate: null })
  await ready()
  expect(screen.getByText('01/12/2026')).toBeInTheDocument()
  await userEvent.type(field('سبب التصحيح'), 'خطأ')
  // After the sale, though before today
  fireEvent.change(field(/تاريخ الاستحقاق/), { target: { value: '2026-11-30' } })
  await click('مراجعة الفاتورة')
  expect(field(/تاريخ الاستحقاق/)).toHaveAccessibleDescription(
    'تاريخ الاستحقاق لا يكون قبل تاريخ الفاتورة',
  )
  fireEvent.change(field(/تاريخ الاستحقاق/), { target: { value: '2026-12-10' } })
  await click('مراجعة الفاتورة')
  expect(screen.getByRole('group')).toHaveTextContent('بتاريخ 01/12/2026')
})

it('shows the date of the wrong invoice as text, and leaves it to the server', async () => {
  await open({ ...wrong, invoiceDate: '2026-12-01' })
  await ready()
  expect(screen.getByText('01/12/2026')).toBeInTheDocument()
  expect(screen.queryByLabelText('تاريخ الفاتورة')).not.toBeInTheDocument()
  await userEvent.type(field('سبب التصحيح'), 'خطأ')
  await click('مراجعة الفاتورة')
  await click('تأكيد التصحيح')
  await screen.findByRole('status')
  expect(sent[0].replacement.invoiceDate).toBeNull()
})

it('asks again when the price of the product changed after the sale', async () => {
  await open(wrong)
  await ready()
  await userEvent.type(field('سبب التصحيح'), 'خطأ')
  await click('مراجعة الفاتورة')
  answer = () =>
    Response.json(
      {
        status: 409,
        code: 'CONFIRMATION_REQUIRED',
        warning: 'PRICE_DIFFERS',
        detail: 'سعر البيع يختلف',
        data: { prices: [{ productId: 26, listPrice: '30.000' }] },
      },
      { status: 409 },
    )
  await click('تأكيد التصحيح')
  expect(await screen.findByRole('alert')).toHaveTextContent('خصم 7.000 د.أ للقطعة')
  answer = () => Response.json(saved, { status: 201 })
  await click('نعم، احفظ بهذا السعر')
  await screen.findByRole('status')
  expect(sent[1].replacement.confirmed).toEqual(['PRICE_DIFFERS'])
  expect(sent[1].replacement.items[0]).toMatchObject({ unitPrice: '23.000', listPrice: '30.000' })
})

it('has no question about the prices of a past day', async () => {
  await open({
    ...wrong,
    invoiceDate: '2026-12-01',
    items: [
      { ...item, unitPrice: '20.000' },
      { ...item, id: 2, productId: 230, description: 'سماعات', listPrice: null },
    ],
  })
  await ready()
  await userEvent.type(field('سبب التصحيح'), 'خطأ')
  await click('مراجعة الفاتورة')
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  await click('تأكيد التصحيح')
  await screen.findByRole('status')
  expect(sent[0].replacement.confirmed).toEqual([])
})

it('sends the same key after a lost answer', async () => {
  await open(wrong)
  await ready()
  await userEvent.type(field('سبب التصحيح'), 'خطأ')
  await click('مراجعة الفاتورة')
  answer = () => new Response('', { status: 502 })
  await click('تأكيد التصحيح')
  expect(await screen.findByRole('alert')).toHaveTextContent('ولن تتكرر')
  answer = () => Response.json(saved)
  await click('تأكيد التصحيح')
  await screen.findByRole('status')
  expect(sent[1]).toEqual(sent[0])
})

it('shows a refusal of the server where it belongs', async () => {
  const router = await open(wrong)
  await ready()
  await userEvent.type(field('سبب التصحيح'), 'خطأ')
  await click('مراجعة الفاتورة')
  answer = problem(422, 'VALIDATION_FAILED', 'راجع الحقول', {
    'items[1].productId': 'هذه السلعة موقوفة. أزلها من الفاتورة',
  })
  await click('تأكيد التصحيح')
  expect(await screen.findByText('هذه السلعة موقوفة. أزلها من الفاتورة')).toHaveFocus()
  expect(field('سبب التصحيح')).toHaveValue('خطأ')

  await click('مراجعة الفاتورة')
  answer = problem(409, 'INVOICE_ALREADY_VOIDED', 'هذه الفاتورة ملغاة سابقًا.')
  await click('تأكيد التصحيح')
  expect(await screen.findByRole('alert')).toHaveTextContent('هذه الفاتورة ملغاة سابقًا.')

  answer = problem(409, 'REQUEST_KEY_USED', 'حُفظت هذه الفاتورة سابقًا برقم 1040')
  await click('تأكيد التصحيح')
  await userEvent.click(await screen.findByRole('button', { name: 'فتح الفاتورة' }))
  expect(router.state.location.pathname).toBe('/invoices/36')
})

it('leaves out the search for products without the permission to add invoices', async () => {
  await open(wrong, editor)
  await ready()
  expect(screen.queryByRole('combobox')).not.toBeInTheDocument()
  await click('إزالة شاحن سريع')
  expect(screen.getByRole('button', { name: 'مراجعة الفاتورة' })).toHaveFocus()
  await click('إزالة سماعات')
  await userEvent.type(field('سبب التصحيح'), 'خطأ')
  await click('مراجعة الفاتورة')
  expect(screen.getByRole('alert')).toHaveTextContent('أضف سلعة واحدة على الأقل')
  expect(screen.getByRole('alert')).toHaveFocus()
})

it.each([
  ['a voided invoice', { status: 'VOIDED' }, admin, 'هذه الفاتورة ملغاة سابقًا.'],
  ['a payment', { status: 'PAID' }, admin, 'لا يمكن تصحيح الفاتورة لأن عليها دفعات.'],
  ['an old debt', { type: 'OPENING_BALANCE' }, admin, 'الدين القديم لا يُصحح.'],
  ['another day', { invoiceDate: '2026-12-25' }, editor, 'لمن لديه صلاحية كاملة فقط.'],
  ['one product twice', { items: [item, { ...item, id: 9 }] }, admin, 'سطران للسلعة نفسها'],
] as [string, Partial<Invoice>, CurrentUser, string][])(
  'does not open the form for %s',
  async (_, change, as, message) => {
    await open({ ...wrong, ...change }, as)
    await ready()
    expect(screen.getByRole('alert')).toHaveTextContent(message)
    expect(screen.queryByRole('button', { name: 'مراجعة الفاتورة' })).not.toBeInTheDocument()
  },
)

it('is closed to whoever may not edit invoices', async () => {
  await open(wrong, { ...editor, permissions: ['INVOICES:view', 'INVOICES:create'] })
  await screen.findByRole('heading', { name: 'لا تملك صلاحية' })
})

it('says that the invoice does not exist', async () => {
  await open(problem(404, 'INVOICE_NOT_FOUND', 'الفاتورة غير موجودة.'))
  expect(await screen.findByRole('alert')).toHaveTextContent('الفاتورة غير موجودة.')
})
