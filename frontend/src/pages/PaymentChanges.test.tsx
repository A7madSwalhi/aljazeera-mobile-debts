import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { PaymentPreview } from '../payment-rules.ts'
import { createRoutes } from '../routes.tsx'
import { sectionGroups } from '../sections.ts'
import type { CurrentUser } from '../session.ts'
import type { Invoice, Receipt } from './use-invoice.ts'
import type { Payment } from './use-payment.ts'

/** Voiding and correcting a payment from the page of its invoice (UC-08). */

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
  permissions: ['INVOICES:view', 'PAYMENTS:view', ...permissions],
})

const receipt: Receipt = {
  id: 94,
  receiptNo: 2094,
  paidAt: '2026-12-25',
  method: 'CASH',
  amount: '40.000',
  remainingAfter: '50.000',
  first: false,
  replacesNo: null,
}
const invoice: Invoice = {
  id: 36,
  invoiceNo: 1036,
  type: 'SALE',
  status: 'PARTIALLY_PAID',
  customerId: 5,
  customerName: 'محمد العلي',
  invoiceDate: '2026-11-15',
  dueDate: null,
  notes: null,
  totalAmount: '90.000',
  paid: '40.000',
  remaining: '50.000',
  discountTotal: null,
  items: [],
  payments: [receipt],
  voidedPayments: [],
  voided: null,
  replaces: null,
}
const voidedReceipt = {
  id: 94,
  receiptNo: 2094,
  paidAt: '2026-12-25',
  method: 'CASH' as const,
  amount: '40.000',
  reason: 'خطأ في المبلغ',
  replacementNo: null,
}
/** 50.000 of it all, and 40.000 of that on this invoice. */
const wrong: Payment = {
  id: 94,
  receiptNo: 2094,
  customerName: 'محمد العلي',
  amount: '50.000',
  method: 'CASH',
  paidAt: '2026-12-25',
  customerBalance: '150.000',
  allocations: [
    { invoiceId: 36, invoiceNo: 1036, type: 'SALE', amount: '40.000' },
    { invoiceId: 42, invoiceNo: 1042, type: 'SALE', amount: '10.000' },
  ],
  voided: null,
  replaces: null,
}
const right: Payment = {
  ...wrong,
  id: 95,
  receiptNo: 2095,
  amount: '5.000',
  customerBalance: '195.000',
  replaces: { id: 94, receiptNo: 2094 },
}
const preview: PaymentPreview = {
  customerName: 'محمد العلي',
  amount: '5.000',
  paidAt: '2026-12-25',
  balanceBefore: '150.000',
  balanceAfter: '195.000',
  allocations: [{ invoiceId: 36, invoiceNo: 1036, type: 'SALE', amount: '5.000' }],
  similarPayment: null,
}

const fetchMock = vi.fn<typeof fetch>()
let user: CurrentUser
/** What the server has now. */
let page: Invoice
let payment: () => Response
type Answer = () => Response | Promise<Response>
let answers: Record<'void' | 'correct' | 'correct/preview', Answer>
let sent: [path: string, body: Record<string, unknown>][]

const refusal = (status: number, code: string, detail: string, more = {}) =>
  Response.json({ status, code, detail, ...more }, { status })

beforeEach(() => {
  vi.useFakeTimers({ now: new Date('2026-12-25T08:00:00Z'), toFake: ['Date'] })
  user = admin
  page = invoice
  payment = () => Response.json(wrong)
  sent = []
  answers = {
    void: () => Response.json({ ...wrong, customerBalance: '200.000' }),
    correct: () => Response.json(right, { status: 201 }),
    'correct/preview': () => Response.json(preview),
  }
  vi.stubGlobal('fetch', fetchMock)
  fetchMock.mockImplementation(async (input, init) => {
    const path = String(input)
    if (path === '/api/auth/me') return Response.json(user)
    if (path === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 't' })
    if (path === '/api/invoices/36') return Response.json(page)
    if (path === '/api/payments/94') return payment()
    const change = path.replace('/api/payments/94/', '') as keyof typeof answers
    sent.push([change, JSON.parse(String(init!.body))])
    return answers[change]()
  })
})
afterEach(() => {
  vi.useRealTimers()
  vi.unstubAllGlobals()
  fetchMock.mockReset()
})

async function open(as = admin) {
  user = as
  const router = createMemoryRouter(createRoutes(sectionGroups), {
    initialEntries: ['/invoices/36'],
  })
  render(<RouterProvider router={router} />)
  await screen.findByRole('heading', { level: 1, name: 'فاتورة 1036' })
}

const button = (name: string) => screen.queryByRole('button', { name })
const click = (name: string) => userEvent.click(button(name)!)
const VOID = 'إلغاء الإيصال R-2094'
const CORRECT = 'تصحيح الإيصال R-2094'
const cells = () =>
  within(screen.getByRole('table', { name: 'الدفعات' }))
    .getAllByRole('row')
    .slice(1)
    .map((row) => [...row.children].slice(0, 5).map((cell) => cell.textContent))
const alreadyVoided = () => refusal(409, 'PAYMENT_ALREADY_VOIDED', 'هذه الدفعة ملغاة سابقًا.')

it.each([
  ['an ADMIN', admin, '2026-12-24', true, true],
  ['a VIEWER', { ...admin, role: 'VIEWER' } as CurrentUser, '2026-12-25', false, false],
  ['payments to add', custom('PAYMENTS:create'), '2026-12-25', false, false],
  ['invoices to edit', custom('INVOICES:edit'), '2026-12-25', false, false],
  ['payments to edit, today', custom('PAYMENTS:edit'), '2026-12-25', true, true],
  ['payments to edit, another day', custom('PAYMENTS:edit'), '2026-12-24', true, false],
])('with %s the buttons follow the permission', async (_, as, paidAt, canVoid, canCorrect) => {
  page = { ...invoice, payments: [{ ...receipt, paidAt }] }
  await open(as)
  expect(button(VOID) !== null).toBe(canVoid)
  expect(button(CORRECT) !== null).toBe(canCorrect)
  // Seeing the payment is enough to print it
  expect(button('تنزيل PDF للإيصال R-2094')).toBeInTheDocument()
})

it('shows the voided payment and its replacement, each with the other', async () => {
  page = {
    ...invoice,
    payments: [{ ...receipt, id: 95, receiptNo: 2095, amount: '5.000', replacesNo: 2094 }],
    voidedPayments: [{ ...voidedReceipt, replacementNo: 2095 }],
  }
  await open()
  expect(cells()).toEqual([
    ['R-2095بدل R-2094', '25/12/2026', 'نقدًا', '5.000', '50.000'],
    ['R-2094ملغاة: خطأ في المبلغالبديل R-2095', '25/12/2026', 'نقدًا', '40.000', ''],
  ])
  expect(button(VOID)).not.toBeInTheDocument()
  expect(button(CORRECT)).not.toBeInTheDocument()
  expect(button('تنزيل PDF للإيصال R-2095')).toBeInTheDocument()
  expect(button('تنزيل PDF للإيصال R-2094')).not.toBeInTheDocument()
})

it('shows a voided payment also when none is left', async () => {
  page = { ...invoice, payments: [], voidedPayments: [voidedReceipt] }
  await open()
  expect(cells()).toHaveLength(1)
  expect(screen.queryByText('لا توجد دفعات.')).not.toBeInTheDocument()
  expect(screen.queryByText('الإجراء')).not.toBeInTheDocument()
})

// ---- voiding

const reasonOfVoid = () => screen.getByLabelText('سبب الإلغاء')

it('voids all of the payment, after showing the balance and the invoices', async () => {
  await open()
  await click(VOID)
  const dialog = await screen.findByRole('dialog', { name: 'إلغاء الإيصال R-2094؟' })
  await screen.findByText('الرصيد بعد الإلغاء')
  expect(dialog).toHaveTextContent('يزيد دين محمد العلي بقيمة 50.000 د.أ')
  expect(dialog).toHaveTextContent('الرصيد الآن150.000 د.أالرصيد بعد الإلغاء200.000 د.أ')
  expect(dialog).toHaveTextContent('فاتورة 1036: 40.000 د.أفاتورة 1042: 10.000 د.أ')
  await click('نعم، تأكيد الإلغاء')
  expect(reasonOfVoid()).toHaveAccessibleDescription('اكتب السبب')
  expect(sent).toEqual([])

  page = { ...invoice, status: 'UNPAID', payments: [], voidedPayments: [voidedReceipt] }
  await userEvent.type(reasonOfVoid(), ' خطأ  في المبلغ ')
  await click('نعم، تأكيد الإلغاء')
  const message = await screen.findByRole('status')
  expect(message).toHaveTextContent('أُلغي الإيصال R-2094. رصيد محمد العلي الآن 200.000 د.أ.')
  expect(message.parentElement).toHaveFocus()
  expect(sent).toEqual([['void', { reason: 'خطأ في المبلغ' }]])
  expect(await screen.findByText('ملغاة: خطأ في المبلغ')).toBeInTheDocument()
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
})

it('says that someone else voided it', async () => {
  await open()
  await click(VOID)
  await screen.findByText('الرصيد بعد الإلغاء')
  answers.void = alreadyVoided
  await userEvent.type(reasonOfVoid(), 'خطأ')
  await click('نعم، تأكيد الإلغاء')
  expect(await screen.findByRole('alert')).toHaveTextContent('هذه الدفعة ملغاة سابقًا.')
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
})

it('asks nothing before it knows the payment', async () => {
  payment = () => new Response('', { status: 500 })
  await open()
  await click(VOID)
  expect(await screen.findByRole('alert')).toHaveTextContent('حدث خطأ في النظام')
  expect(button('نعم، تأكيد الإلغاء')).not.toBeInTheDocument()
  payment = () => Response.json({ ...wrong, voided: { reason: 'خطأ', replacement: null } })
  await click('إعادة المحاولة')
  expect(await screen.findByText('هذه الدفعة ملغاة سابقًا.')).toBeInTheDocument()
  expect(button('نعم، تأكيد الإلغاء')).not.toBeInTheDocument()
  await click('رجوع')
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
})

// ---- correcting

const amount = () => screen.getByLabelText('المبلغ الصحيح (د.أ)')
const reason = () => screen.getByLabelText('سبب التصحيح')
const REVIEW = 'مراجعة التصحيح'
const CONFIRM = 'تأكيد التصحيح'
const review = () => screen.findByRole('group', { name: 'تأكد من المبلغ قبل الحفظ' })

async function openCorrection() {
  await open()
  await click(CORRECT)
  await screen.findByLabelText('المبلغ الصحيح (د.أ)')
}

async function openReview() {
  await openCorrection()
  await userEvent.type(amount(), '٥')
  await userEvent.type(reason(), 'خطأ في  المبلغ')
  await click(REVIEW)
  return review()
}

/** What the page says it saw. */
const accepted = {
  reviewed: {
    paidAt: '2026-12-25',
    balance: '150.000',
    allocations: [{ invoiceId: 36, amount: '5.000' }],
    similarReceiptNo: null,
  },
  confirmed: [],
}

// TC-15
it('corrects 50.000 to 5.000 after a review of the balance', async () => {
  const shown = await openReview()
  expect(shown).toHaveTextContent('يُلغى الإيصال R-2094 بقيمة 50.000 د.أ، ويُسجل بدله:')
  expect(shown).toHaveTextContent('5.000 د.أ، نقدًا، 25/12/2026')
  expect(shown).toHaveTextContent('الرصيد الآن150.000 د.أالرصيد بعد التصحيح195.000 د.أ')
  expect(shown).toHaveTextContent('فاتورة 1036: 5.000 د.أ')
  page = { ...invoice, payments: [{ ...receipt, id: 95, receiptNo: 2095, replacesNo: 2094 }] }
  await click(CONFIRM)
  const message = await screen.findByRole('status')
  expect(message).toHaveTextContent(
    'تم التصحيح. أُلغي الإيصال R-2094 وسُجل بدله R-2095 بقيمة 5.000 د.أ. رصيد محمد العلي الآن 195.000 د.أ.',
  )
  expect(message.parentElement).toHaveFocus()
  const request = {
    requestKey: expect.stringMatching(/^[\da-f-]{36}$/),
    amount: '5',
    reason: 'خطأ في المبلغ',
  }
  expect(sent).toEqual([
    ['correct/preview', request],
    ['correct', { ...request, ...accepted }],
  ])
  expect(sent[0][1].requestKey).toBe(sent[1][1].requestKey)
  expect(await screen.findByText(/^بدل/)).toBeInTheDocument()
})

it('shows the balance after the correction while the amount is typed', async () => {
  await openCorrection()
  expect(amount()).toHaveFocus()
  const line = screen.getByText(/وبعد التصحيح/)
  expect(line).toHaveTextContent('الرصيد الآن 150.000 د.أ، وبعد التصحيح …')
  await userEvent.type(amount(), '5')
  expect(line).toHaveTextContent('وبعد التصحيح 195.000 د.أ')
  await userEvent.clear(amount())
  await userEvent.type(amount(), '200.001')
  expect(amount()).toHaveAccessibleDescription(
    'المبلغ أكبر من المتبقي بعد إلغاء الدفعة، وهو 200.000 د.أ',
  )
  expect(line).toHaveTextContent('وبعد التصحيح …')
  await click(REVIEW)
  expect(sent).toEqual([])
})

it('needs an amount and a reason', async () => {
  await openCorrection()
  await click(REVIEW)
  expect(amount()).toHaveFocus()
  expect(amount()).toHaveAccessibleDescription(/أدخل مبلغًا أكبر من صفر/)
  expect(reason()).toHaveAccessibleDescription('اكتب السبب')
  expect(sent).toEqual([])
})

it('gives the focus back when it is closed', async () => {
  await openCorrection()
  await click('رجوع')
  expect(screen.queryByLabelText('سبب التصحيح')).not.toBeInTheDocument()
  expect(button(CORRECT)).toHaveFocus()
})

it('goes back from the review with what was typed', async () => {
  await openReview()
  await click('تعديل المبلغ')
  expect(amount()).toHaveValue('5')
  expect(reason()).toHaveValue('خطأ في  المبلغ')
})

it('shows the refusal of the server at the amount', async () => {
  const detail = 'المبلغ أكبر من المتبقي على فواتير هذه الدفعة بعد إلغائها، وهو 4.000 د.أ'
  answers['correct/preview'] = () =>
    refusal(422, 'AMOUNT_EXCEEDS_BALANCE', detail, { errors: { amount: detail } })
  await openCorrection()
  await userEvent.type(amount(), '5')
  await userEvent.type(reason(), 'خطأ')
  await click(REVIEW)
  await waitFor(() => expect(amount()).toHaveAccessibleDescription(detail))
  expect(amount()).toHaveFocus()
})

it('asks again with the new numbers', async () => {
  await openReview()
  const now = { ...preview, balanceBefore: '130.000', balanceAfter: '175.000' }
  answers.correct = () =>
    refusal(409, 'REVIEW_OUTDATED', 'الأرقام تغيّرت بعد المراجعة.', { data: { preview: now } })
  await click(CONFIRM)
  expect(await screen.findByRole('alert')).toHaveTextContent('الأرقام تغيّرت')
  expect(await review()).toHaveTextContent('الرصيد بعد التصحيح175.000 د.أ')
  answers.correct = () => Response.json(right, { status: 201 })
  await click(CONFIRM)
  expect(await screen.findByRole('status')).toHaveTextContent('تم التصحيح')
  expect(sent.at(-1)![1]).toMatchObject({ reviewed: { balance: '130.000' } })
})

it('keeps the review after a lost answer, and sends the same again', async () => {
  await openReview()
  answers.correct = () => new Response('', { status: 502 })
  await click(CONFIRM)
  expect(await screen.findByText(/أكّده مرة أخرى كما هو، ولن يتكرر/)).toBeInTheDocument()
  answers.correct = () => Response.json(right)
  await click(CONFIRM)
  expect(await screen.findByRole('status')).toHaveTextContent('تم التصحيح')
  expect(sent[2]).toEqual(sent[1])
})

it('shows a failure of the review in the form', async () => {
  answers['correct/preview'] = () => refusal(403, 'ACCESS_DENIED', 'لصلاحية كاملة فقط.')
  await openCorrection()
  await userEvent.type(amount(), '5')
  await userEvent.type(reason(), 'خطأ')
  await click(REVIEW)
  expect(await screen.findByRole('alert')).toHaveTextContent('لصلاحية كاملة فقط.')
  expect(amount()).toHaveValue('5')
})

it.each([
  ['voided meanwhile', alreadyVoided, 'هذه الدفعة ملغاة سابقًا.'],
  [
    'saved before',
    () => refusal(409, 'REQUEST_KEY_USED', 'حُفظ هذا التصحيح سابقًا بالإيصال R-2095، ولن يتكرر.'),
    'R-2095، ولن يتكرر',
  ],
])('closes when it was %s, and shows the page as it is now', async (_, answer, text) => {
  await openReview()
  answers.correct = answer
  page = { ...invoice, payments: [], voidedPayments: [voidedReceipt] }
  await click(CONFIRM)
  expect(await screen.findByRole('alert')).toHaveTextContent(text)
  expect(await screen.findByText('ملغاة: خطأ في المبلغ')).toBeInTheDocument()
  expect(screen.queryByRole('group')).not.toBeInTheDocument()
})

it('has no form for a payment that is voided already', async () => {
  payment = () => Response.json({ ...wrong, voided: { reason: 'خطأ', replacement: null } })
  await open()
  await click(CORRECT)
  expect(await screen.findByRole('alert')).toHaveTextContent('هذه الدفعة ملغاة سابقًا.')
  await click('رجوع')
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
})
