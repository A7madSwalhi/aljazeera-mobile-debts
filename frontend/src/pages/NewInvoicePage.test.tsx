import { cleanup, act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, Link, Outlet, RouterProvider } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { APP_ROUTE, type CurrentUser } from '../session.ts'
import { NewInvoicePage } from './NewInvoicePage.tsx'

const sara = { id: 2, fullName: 'سارة حداد', phone: '0780000102' }
/** Only the list of the customers page has him. */
const omar = { id: 3, fullName: 'عمر الخطيب', phone: '0790000109', active: false }
const phone = { id: 26, name: 'Samsung Galaxy A17', defaultPrice: '199.000', active: true }
const card = { id: 230, name: 'أورنج نص بنص 5 دينار', defaultPrice: '6.550', active: true }
/** What the scanner reads. */
const barcodes = new Map([
  ['111', phone],
  ['222', card],
])

const admin: CurrentUser = {
  id: 1,
  username: 'owner',
  fullName: 'صاحب المحل',
  role: 'ADMIN',
  mustChangePassword: false,
  permissions: [],
}
const seller: CurrentUser = {
  ...admin,
  role: 'CUSTOM',
  permissions: ['INVOICES:view', 'INVOICES:create'],
}

type Body = {
  requestKey: string
  customerId: number
  invoiceDate: string | null
  dueDate: string | null
  firstPayment: { amount: string; method: string } | null
  confirmed: string[]
  items: { productId: number; quantity: number; unitPrice: string; listPrice: string }[]
}

const fetchMock = vi.fn<typeof fetch>()
const saved = { id: 9, invoiceNo: 1043, totalAmount: '212.100' }
const savedInvoice = () =>
  Response.json({ ...saved, debtAmount: '212.100', receiptNo: null }, { status: 201 })
const refusal = (status: number, code: string, detail: string, errors = {}) =>
  Response.json({ status, code, detail, errors }, { status })
/** The answer to the save. */
let answer: () => Response | Promise<Response>
/** Every invoice that was sent. */
let sent: Body[]
/** Every address that was read. */
let asked: Set<string>
/** The account that the page was opened from. */
let account: () => Response

beforeEach(() => {
  // 11:00 in Amman. Only the date: the timers of the pickers stay real
  vi.useFakeTimers({ now: new Date('2026-12-26T08:00:00Z'), toFake: ['Date'] })
  sent = []
  asked = new Set()
  answer = savedInvoice
  account = () => Response.json({ id: 8, fullName: 'هبة ناصر', phone: '0790000108', active: true })
  Element.prototype.scrollIntoView = () => {}
  vi.stubGlobal('fetch', fetchMock)
  fetchMock.mockImplementation(async (input, init) => {
    const { pathname, searchParams } = new URL(String(input), 'http://shop')
    if (pathname === '/api/auth/csrf')
      return Response.json({ headerName: 'X-CSRF-TOKEN', token: 't' })
    if (init?.method === 'POST' && pathname === '/api/customers')
      return Response.json({ id: 7 }, { status: 201 })
    if (init?.method === 'POST') {
      sent.push(JSON.parse(String(init.body)))
      return answer()
    }
    asked.add(pathname)
    if (pathname === '/api/customers/8') return account()
    const scanned = barcodes.get(searchParams.get('barcode') ?? '')
    const items =
      pathname === '/api/customers'
        ? [{ ...sara, active: true, remaining: '9.000' }, omar]
        : pathname.endsWith('/customers')
          ? [sara].filter(({ fullName }) => fullName.includes(searchParams.get('q')!))
          : scanned
            ? [scanned]
            : []
    return Response.json({ items, page: 0, size: 6, total: items.length })
  })
})
afterEach(() => {
  vi.useRealTimers()
  vi.unstubAllGlobals()
  fetchMock.mockReset()
})

async function open(user = admin, path = '/invoices/new') {
  const router = createMemoryRouter(
    [
      {
        id: APP_ROUTE,
        loader: () => user,
        element: (
          <>
            <Link to="/invoices/new">القائمة</Link>
            <Outlet />
          </>
        ),
        children: [
          { path: '/invoices/new', element: <NewInvoicePage title="فاتورة جديدة" /> },
          { path: '/', element: <p>المدينون</p> },
        ],
      },
    ],
    { initialEntries: [path] },
  )
  render(<RouterProvider router={router} />)
  await screen.findByRole('heading', { name: 'فاتورة جديدة' })
}

const button = (name: string | RegExp) => screen.getByRole('button', { name })
const click = (name: string | RegExp) => userEvent.click(button(name))
const field = (label: string | RegExp) => screen.getByLabelText<HTMLInputElement>(label)
const customerField = () => screen.getByRole<HTMLInputElement>('combobox', { name: 'الزبون' })
const productField = () => screen.getByRole<HTMLInputElement>('combobox', { name: 'أضف سلعة' })
const review = () => click('مراجعة الفاتورة')
const save = () => click('حفظ الفاتورة')
const DUE = /تاريخ الاستحقاق/
const DATE = 'تاريخ الفاتورة'
const setDate = (date: string) => fireEvent.change(field(DATE), { target: { value: date } })
const setDue = (date: string) => fireEvent.change(field(DUE), { target: { value: date } })
async function retype(label: string, text: string) {
  await userEvent.clear(field(label))
  if (text) await userEvent.type(field(label), text)
}
/** As a barcode scanner does. */
async function scan(barcode: string) {
  await userEvent.type(productField(), `${barcode}{Enter}`)
  await waitFor(() => expect(productField()).toHaveValue(''))
}
async function chooseSara() {
  await userEvent.type(customerField(), 'سارة')
  await userEvent.click(await screen.findByRole('option', { name: /سارة/ }))
}
/** The invoice of the design: 199.000 and 2 × 6.550. */
async function fill() {
  await chooseSara()
  await scan('111')
  await scan('222')
  await scan('222')
}
const QUANTITY = `كمية ${card.name}`
const PRICE = `سعر ${phone.name}`
const CONFIRM = 'نعم، احفظ بهذا السعر'

it('adds the products with their prices, and one more piece for a second scan', async () => {
  await open()
  await fill()
  expect(field(PRICE)).toHaveValue('199.000')
  expect(field(QUANTITY)).toHaveValue('2')
  const row = screen.getByRole('row', { name: /أورنج/ })
  expect(within(row).getByText('13.100')).toBeInTheDocument()
  expect(screen.getAllByText('212.100')).toHaveLength(2)
})

it('shows a total of nine digits smaller, so that it stays inside its card', async () => {
  await open()
  await fill()
  const debt = () => screen.getByText('يُسجل دينًا').nextElementSibling
  expect(debt()).toHaveClass('text-[36px]')
  const price = () => field(PRICE).closest('.w-28, .w-36')
  expect(price()).toHaveClass('w-28')
  await retype(PRICE, '999999000.125')
  expect(debt()).toHaveTextContent('999999013.225')
  expect(debt()).toHaveClass('text-2xl')
  // And the whole price shows in its field
  expect(price()).toHaveClass('w-36')
})

it('reviews the invoice, saves it once and shows its number', async () => {
  await open()
  await fill()
  await retype(PRICE, '١٩٠٫٥')
  await retype(QUANTITY, '٣')
  setDue('2027-01-25')
  await review()

  const step = screen.getByRole('group', { name: 'تأكد من الفاتورة قبل الحفظ' })
  expect(step).toHaveFocus()
  expect(step).toHaveTextContent(
    'سارة حداد، بتاريخ 26/12/2026، مجموع الفاتورة 210.150 د.أ، والدفعة الأولى لا يوجد، وتاريخ الاستحقاق 25/01/2027.',
  )
  expect(sent).toEqual([])

  await userEvent.dblClick(button(CONFIRM))
  const message = (await screen.findByText('حُفظت الفاتورة 1043')).closest('[role=status]')
  expect(message).toHaveFocus()
  // The amount of the server, not of the page
  expect(message).toHaveTextContent('أُضيف 212.100 د.أ إلى دين سارة حداد.')
  expect(sent).toEqual([
    {
      requestKey: expect.stringMatching(/^[\da-f-]{36}$/),
      customerId: 2,
      invoiceDate: null,
      dueDate: '2027-01-25',
      firstPayment: null,
      confirmed: ['PRICE_DIFFERS'],
      items: [
        { productId: 26, quantity: 1, unitPrice: '190.5', listPrice: '199.000' },
        { productId: 230, quantity: 3, unitPrice: '6.550', listPrice: '6.550' },
      ],
    },
  ])
  await userEvent.click(screen.getByRole('link', { name: 'قائمة المدينين' }))
  expect(await screen.findByText('المدينون')).toBeInTheDocument()
})

it('opens an empty form from the menu after a save, with another key', async () => {
  await open()
  for (const time of [1, 2]) {
    await fill()
    await review()
    await save()
    await screen.findByText('حُفظت الفاتورة 1043')
    expect(sent).toHaveLength(time)
    await userEvent.click(screen.getByRole('link', { name: 'القائمة' }))
    await waitFor(() => expect(customerField()).toHaveValue(''))
    expect(screen.queryByRole('table')).not.toBeInTheDocument()
  }
  expect(sent[1].requestKey).not.toBe(sent[0].requestKey)
})

it('keeps what was typed when the menu opens the same page', async () => {
  await open()
  await fill()
  await userEvent.click(screen.getByRole('link', { name: 'القائمة' }))
  await act(async () => {})
  expect(field(QUANTITY)).toHaveValue('2')
})

// ---- mistakes

it('shows every mistake at its field and goes to the first', async () => {
  await open()
  await review()
  expect(screen.getByText('اختر الزبون')).toBeInTheDocument()
  expect(screen.getByText('أضف سلعة واحدة على الأقل')).toBeInTheDocument()
  expect(customerField()).toHaveFocus()

  await fill()
  expect(screen.queryByText('اختر الزبون')).not.toBeInTheDocument()
  await retype(QUANTITY, '0')
  await retype(PRICE, '')
  setDue('2026-12-25')
  expect(screen.getAllByText('...')).toHaveLength(4)
  await review()
  expect(field(PRICE)).toHaveAccessibleDescription(/أدخل سعرًا أكبر من صفر/)
  expect(field(QUANTITY)).toHaveAccessibleDescription('أدخل كمية صحيحة أكبر من صفر')
  expect(field(DUE)).toHaveAccessibleDescription('تاريخ الاستحقاق لا يكون قبل تاريخ الفاتورة')
  expect(field(PRICE)).toHaveFocus()

  await userEvent.type(field(PRICE), '1')
  expect(field(PRICE)).not.toHaveAttribute('aria-invalid')
  expect(field(QUANTITY)).toHaveAttribute('aria-invalid')
  expect(sent).toEqual([])
})

it('does not take a half-typed due date for no date', async () => {
  await open()
  await fill()
  Object.defineProperty(field(DUE), 'validity', { value: { badInput: true } })
  await review()
  expect(field(DUE)).toHaveAccessibleDescription('أكمل تاريخ الاستحقاق أو امسحه')
})

it('refuses a total that is too large', async () => {
  await open()
  await fill()
  await retype(PRICE, '999999999.999')
  await review()
  expect(productField()).toHaveAccessibleDescription(/مجموع الفاتورة أكبر من/)
  await click(`إزالة ${phone.name}`)
  expect(productField()).not.toHaveAttribute('aria-invalid')
})

it('removes a line and goes back to the search', async () => {
  await open()
  await fill()
  await click(`إزالة ${phone.name}`)
  expect(screen.queryByText(phone.name)).not.toBeInTheDocument()
  expect(productField()).toHaveFocus()
  expect(screen.getAllByText('13.100')).toHaveLength(3)
  await click(`إزالة ${card.name}`)
  expect(screen.getByText('أضف سلعة واحدة على الأقل.')).toBeInTheDocument()
})

it('goes back from the review with everything typed', async () => {
  await open()
  await fill()
  await review()
  await click('تعديل')
  expect(button('مراجعة الفاتورة')).toHaveFocus()
  expect(customerField()).toHaveValue('سارة حداد، 0780000102')
  expect(field(QUANTITY)).toHaveValue('2')
})

// ---- the first payment

const PAID = /دفعة أولى/
const method = (name: string) => screen.getByRole('radio', { name })

it('saves what the customer paid now, and shows the debt and the receipt', async () => {
  await open()
  await fill()
  expect(screen.queryByRole('radio')).not.toBeInTheDocument()
  await userEvent.type(field(PAID), '٦٠٫٥')
  expect(screen.getAllByText('212.100')).toHaveLength(1)
  expect(screen.getByText('151.600')).toBeInTheDocument()
  expect(method('نقدًا')).toBeChecked()
  await userEvent.click(method('كليك'))
  await review()
  expect(screen.getByRole('group')).toHaveTextContent(
    'مجموع الفاتورة 212.100 د.أ، والدفعة الأولى 60.500 د.أ كليك.',
  )
  expect(screen.getByText('151.600')).toBeInTheDocument()

  answer = () => Response.json({ ...saved, debtAmount: '151.600', receiptNo: 1007 })
  await save()
  const message = (await screen.findByText('حُفظت الفاتورة 1043')).closest('[role=status]')
  expect(message).toHaveTextContent('أُضيف 151.600 د.أ إلى دين سارة حداد.')
  expect(message).toHaveTextContent('حُفظت الدفعة الأولى بالإيصال R-1007.')
  expect(sent[0].firstPayment).toEqual({ amount: '60.500', method: 'CLIQ' })
})

it('refuses a first payment of zero, or of the total', async () => {
  await open()
  await fill()
  await userEvent.type(field(PAID), '0')
  expect(screen.getByText('...')).toBeInTheDocument()
  await review()
  expect(field(PAID)).toHaveAccessibleDescription(/أدخل دفعة أولى صحيحة/)
  expect(field(PAID)).toHaveFocus()

  await userEvent.clear(field(PAID))
  await userEvent.type(field(PAID), '212.100')
  expect(field(PAID)).not.toHaveAttribute('aria-invalid')
  await review()
  expect(field(PAID)).toHaveAccessibleDescription(/يجب أن تكون أقل من مجموع الفاتورة/)

  // Another piece makes the same payment right
  await retype(QUANTITY, '3')
  expect(field(PAID)).not.toHaveAttribute('aria-invalid')
  await review()
  expect(button('حفظ الفاتورة')).toBeInTheDocument()
  expect(sent).toEqual([])
})

it('shows a refusal of the first payment at its field', async () => {
  await open()
  await fill()
  await userEvent.type(field(PAID), '60')
  await review()
  answer = () =>
    refusal(422, 'VALIDATION_FAILED', 'راجع الحقول', { 'firstPayment.amount': 'أقل من المجموع' })
  await save()
  await waitFor(() => expect(field(PAID)).toHaveAccessibleDescription(/أقل من المجموع/))
  expect(field(PAID)).toHaveFocus()
  expect(field(PAID)).toHaveValue('60')
})

// ---- a new customer from inside the invoice

it('adds a customer and chooses it, and the items stay', async () => {
  await open()
  await scan('111')
  await click('زبون جديد')
  await review()
  expect(screen.getByRole('alert')).toHaveTextContent('احفظ الزبون الجديد أو اضغط "رجوع"')

  await userEvent.type(field('اسم الزبون'), 'أحمد النمر')
  await userEvent.type(field('رقم الهاتف'), '0790000107')
  await click('حفظ الزبون')
  await waitFor(() => expect(customerField()).toHaveValue('أحمد النمر، 0790000107'))
  expect(customerField()).toHaveFocus()
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()

  await review()
  await save()
  await screen.findByText('حُفظت الفاتورة 1043')
  expect(sent[0]).toMatchObject({ customerId: 7, items: [{ productId: 26 }] })
})

it('keeps the chosen customer when the new one is not saved', async () => {
  await open()
  await chooseSara()
  await click('زبون جديد')
  await click('رجوع')
  expect(button('زبون جديد')).toHaveFocus()
  expect(customerField()).toHaveValue('سارة حداد، 0780000102')
})

/** The lists of customers and products are closed to this user, so the page must not ask them. */
it('sells for a user who may see neither the customers nor the products', async () => {
  await open(seller)
  expect(screen.queryByRole('button', { name: 'زبون جديد' })).not.toBeInTheDocument()
  expect(screen.queryByRole('link', { name: /إدارة السلع/ })).not.toBeInTheDocument()
  expect(screen.queryByLabelText(PAID)).not.toBeInTheDocument()
  expect(screen.queryByLabelText(DATE)).not.toBeInTheDocument()
  expect(screen.getByText('26/12/2026، اليوم')).toBeInTheDocument()
  await fill()
  await review()
  expect(screen.getByRole('group')).not.toHaveTextContent('الدفعة الأولى')
  await save()
  await screen.findByText('حُفظت الفاتورة 1043')
  expect(sent[0]).toMatchObject({ firstPayment: null, invoiceDate: null })
  expect(screen.queryByRole('link', { name: 'قائمة المدينين' })).not.toBeInTheDocument()
  expect([...asked].sort()).toEqual(['/api/invoices/customers', '/api/invoices/products'])
})

it('opens the products in another tab, so that the invoice stays', async () => {
  await open()
  expect(screen.getByRole('link', { name: /إدارة السلع/ })).toHaveAttribute('target', '_blank')
})

// ---- a price other than the price of the product (BR-18)

const QUESTION = 'متأكد أنك لا تريد البيع بالسعر الأصلي؟'
const pricesNow =
  (...prices: [number, string][]) =>
  () =>
    Response.json(
      {
        status: 409,
        code: 'CONFIRMATION_REQUIRED',
        warning: 'PRICE_DIFFERS',
        detail: 'لم تُحفظ الفاتورة، لأن سعر البيع يختلف عن سعر السلعة الحالي.',
        data: { prices: prices.map(([productId, listPrice]) => ({ productId, listPrice })) },
      },
      { status: 409 },
    )

it('asks about a lower and a higher price, for one piece and for all of them', async () => {
  await open()
  await fill()
  expect(screen.queryByText(/الأصلي/)).not.toBeInTheDocument()
  await retype(PRICE, '190')
  await retype(`سعر ${card.name}`, '7')
  const row = screen.getByRole('row', { name: /أورنج/ })
  expect(within(row).getByText(/الأصلي/)).toHaveTextContent('الأصلي 6.550')
  await review()

  const warning = screen.getByRole('alert')
  expect(warning).toHaveTextContent(QUESTION)
  expect(warning).toHaveTextContent(
    'Samsung Galaxy A17: الأصلي 199.000، وسعر البيع 190.000. خصم 9.000 د.أ للقطعة',
  )
  expect(warning).toHaveTextContent(
    'أورنج نص بنص 5 دينار: الأصلي 6.550، وسعر البيع 7.000. زيادة 0.450 د.أ للقطعة، ومجموعها 0.900 د.أ',
  )
  expect(sent).toEqual([])
  await click(CONFIRM)
  await screen.findByText('حُفظت الفاتورة 1043')
  expect(sent[0].confirmed).toEqual(['PRICE_DIFFERS'])
})

it('does not ask for the original price, and claims no confirmation', async () => {
  await open()
  await fill()
  await retype(PRICE, '١٩٩')
  await review()
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  await save()
  await screen.findByText('حُفظت الفاتورة 1043')
  expect(sent[0].confirmed).toEqual([])
})

it('puts the original price back in the review', async () => {
  await open()
  await fill()
  await retype(PRICE, '190')
  await review()
  await click('إرجاع السعر الأصلي')
  expect(screen.queryByText(QUESTION)).not.toBeInTheDocument()
  const step = screen.getByRole('group', { name: 'تأكد من الفاتورة قبل الحفظ' })
  expect(step).toHaveFocus()
  expect(step).toHaveTextContent('مجموع الفاتورة 212.100 د.أ')
  await save()
  await screen.findByText('حُفظت الفاتورة 1043')
  expect(sent[0]).toMatchObject({ confirmed: [], items: [{ unitPrice: '199.000' }, {}] })
})

it('goes back to the form when the original prices make the total too large', async () => {
  phone.defaultPrice = '999999999.999'
  try {
    await open()
    await fill()
    await retype(PRICE, '5')
    await review()
    await click('إرجاع السعر الأصلي')
    expect(productField()).toHaveAccessibleDescription(/مجموع الفاتورة أكبر من/)
    expect(productField()).toHaveFocus()
  } finally {
    phone.defaultPrice = '199.000'
  }
})

it('asks when a price changed after the form was filled, and again when it changed again', async () => {
  await open()
  await fill()
  await review()
  answer = pricesNow([26, '210.000'], [230, '6.550'])
  await save()
  let warning = await screen.findByRole('alert')
  expect(warning).toHaveTextContent('لم تُحفظ الفاتورة')
  expect(warning).toHaveTextContent('الأصلي 210.000، وسعر البيع 199.000. خصم 11.000 د.أ للقطعة')
  expect(warning).not.toHaveTextContent('أورنج')
  expect(sent[0].confirmed).toEqual([])

  answer = pricesNow([26, '205.000'], [230, '6.550'])
  await click(CONFIRM)
  await screen.findByText('6.000')
  warning = screen.getByRole('alert')
  expect(warning).toHaveTextContent('الأصلي 205.000، وسعر البيع 199.000. خصم 6.000 د.أ للقطعة')
  expect(button(CONFIRM)).toHaveFocus()

  answer = savedInvoice
  await click(CONFIRM)
  await screen.findByText('حُفظت الفاتورة 1043')
  // Each yes names the price that was on the screen
  expect(sent.map(({ items }) => items[0].listPrice)).toEqual(['199.000', '210.000', '205.000'])
  expect(new Set(sent.map(({ requestKey }) => requestKey)).size).toBe(1)
})

it('asks about a price together with a first payment, and repeats both after a lost answer', async () => {
  await open()
  await fill()
  await userEvent.type(field(PAID), '60')
  await review()
  answer = pricesNow([26, '210.000'], [230, '6.550'])
  await save()
  expect(await screen.findByRole('alert')).toHaveTextContent('خصم 11.000 د.أ للقطعة')
  expect(screen.getByRole('group')).toHaveTextContent('والدفعة الأولى 60.000 د.أ نقدًا.')
  expect(screen.getByText('152.100')).toBeInTheDocument()

  answer = () => Promise.reject(new TypeError('Failed to fetch'))
  await click(CONFIRM)
  await screen.findByText(/قد تكون الفاتورة حُفظت قبل الخطأ/)
  answer = () => Response.json({ ...saved, debtAmount: '152.100', receiptNo: 1007 })
  await click(CONFIRM)
  await screen.findByText('حُفظت الفاتورة 1043')
  expect(sent).toHaveLength(3)
  expect(sent[1]).toMatchObject({
    requestKey: sent[0].requestKey,
    firstPayment: { amount: '60.000', method: 'CASH' },
    confirmed: ['PRICE_DIFFERS'],
    items: [{ unitPrice: '199.000', listPrice: '210.000' }, {}],
  })
  expect(sent[2]).toEqual(sent[1])
})

it('goes back to the first payment when the original prices leave no debt', async () => {
  await open()
  await fill()
  await retype(PRICE, '300')
  await userEvent.type(field(PAID), '250')
  await review()
  await click('إرجاع السعر الأصلي')
  expect(field(PAID)).toHaveFocus()
  expect(field(PAID)).toHaveValue('250')
  expect(field(PAID)).toHaveAccessibleDescription(/يجب أن تكون أقل من مجموع الفاتورة/)
  expect(field(PRICE)).toHaveValue('199.000')
})

it('takes the newest price when the same product is scanned again', async () => {
  await open()
  await scan('222')
  barcodes.set('222', { ...card, defaultPrice: '8.000' })
  try {
    await scan('222')
  } finally {
    barcodes.set('222', card)
  }
  expect(screen.getByText(/الأصلي/)).toHaveTextContent('الأصلي 8.000')
  expect(field(`سعر ${card.name}`)).toHaveValue('6.550')
})

// ---- a past date (BR-15, BR-17)

it('saves an old invoice with its date and without a question about the price', async () => {
  await open()
  expect(field(DATE)).toHaveValue('2026-12-26')
  expect(field(DATE)).toHaveAccessibleDescription(/^اليوم\. اختر تاريخًا سابقًا/)
  expect(field(DATE)).toHaveAttribute('max', '2026-12-26')
  await fill()
  await retype(PRICE, '170')
  expect(screen.getByText(/الأصلي/)).toBeInTheDocument()
  setDate('2025-03-10')
  expect(screen.queryByText(/الأصلي/)).not.toBeInTheDocument()
  expect(field(DATE)).toHaveAccessibleDescription(/^فاتورة بتاريخ سابق/)
  // Before today, but not before the invoice
  setDue('2025-04-10')
  await review()
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  expect(screen.getByRole('group')).toHaveTextContent(
    'بتاريخ 10/03/2025، مجموع الفاتورة 183.100 د.أ، والدفعة الأولى لا يوجد، وتاريخ الاستحقاق 10/04/2025.',
  )
  await save()
  await screen.findByText('حُفظت الفاتورة 1043')
  expect(sent[0]).toMatchObject({
    invoiceDate: '2025-03-10',
    dueDate: '2025-04-10',
    confirmed: [],
    items: [{ unitPrice: '170' }, {}],
  })
})

it('asks about the price again when the date is back to today', async () => {
  await open()
  await fill()
  await retype(PRICE, '170')
  setDate('2025-03-10')
  setDate('2026-12-26')
  await review()
  expect(screen.getByRole('alert')).toHaveTextContent(QUESTION)
  await click(CONFIRM)
  await screen.findByText('حُفظت الفاتورة 1043')
  expect(sent[0]).toMatchObject({ invoiceDate: null, confirmed: ['PRICE_DIFFERS'] })
})

it('refuses a date that is missing, in the future or half a year', async () => {
  await open()
  await fill()
  for (const [date, message] of [
    ['', 'اختر تاريخ الفاتورة'],
    ['2026-12-27', 'تاريخ الفاتورة لا يمكن أن يكون في المستقبل'],
    ['0026-12-25', 'اكتب سنة التاريخ بأربعة أرقام، مثل 2026'],
  ]) {
    setDate(date)
    expect(field(DATE)).not.toHaveAttribute('aria-invalid')
    await review()
    expect(field(DATE)).toHaveAccessibleDescription(expect.stringContaining(message))
    expect(field(DATE)).toHaveFocus()
  }
  setDate('2025-03-10')
  setDue('2025-03-09')
  await review()
  expect(field(DUE)).toHaveAccessibleDescription('تاريخ الاستحقاق لا يكون قبل تاريخ الفاتورة')
  expect(sent).toEqual([])
})

/** 23:59 and 00:01 in Amman, which is still the day before in UTC. */
it('stays on today when midnight passes while the form is open', async () => {
  vi.setSystemTime(new Date('2026-12-26T20:59:00Z'))
  await open()
  await fill()
  expect(field(DATE)).toHaveValue('2026-12-26')
  vi.setSystemTime(new Date('2026-12-26T21:01:00Z'))
  await review()
  expect(screen.getByRole('group')).toHaveTextContent('بتاريخ 27/12/2026')
  await save()
  await screen.findByText('حُفظت الفاتورة 1043')
  expect(sent[0].invoiceDate).toBeNull()
})

it('shows a refusal of the date at its field', async () => {
  await open()
  await fill()
  setDate('2025-03-10')
  await review()
  answer = () => refusal(422, 'VALIDATION_FAILED', 'راجع الحقول', { invoiceDate: 'في المستقبل' })
  await save()
  await waitFor(() =>
    expect(field(DATE)).toHaveAccessibleDescription(expect.stringContaining('في المستقبل')),
  )
  expect(field(DATE)).toHaveFocus()
})

it('finds a stopped customer only for a past date, and refuses him for today', async () => {
  await open()
  await scan('111')
  await userEvent.type(customerField(), 'عمر')
  expect(await screen.findByText(/إذا كان الزبون موقوفًا/)).toBeInTheDocument()
  expect(asked).not.toContain('/api/customers')

  // The text is still there, and is searched again
  setDate('2025-03-10')
  const option = await screen.findByRole('option', { name: /عمر/ })
  expect(option).toHaveTextContent('موقوف')
  await userEvent.click(option)
  expect(customerField()).toHaveValue('عمر الخطيب، 0790000109، موقوف')
  expect(customerField()).not.toHaveAttribute('aria-invalid')

  setDate('2026-12-26')
  const refused = 'هذا الزبون موقوف. اختر تاريخًا قبل اليوم، أو فعّله أولًا'
  expect(customerField()).toHaveAccessibleDescription(refused)
  await review()
  expect(customerField()).toHaveFocus()
  expect(sent).toEqual([])

  setDate('2026-12-25')
  expect(customerField()).not.toHaveAttribute('aria-invalid')
  await review()
  await save()
  await screen.findByText('حُفظت الفاتورة 1043')
  expect(sent[0]).toMatchObject({ customerId: 3, invoiceDate: '2026-12-25' })
})

// ---- a save that fails

it('sends the same request again after a lost answer', async () => {
  await open()
  await fill()
  await review()
  answer = () => Promise.reject(new TypeError('Failed to fetch'))
  await save()
  const alert = await screen.findByRole('alert')
  expect(alert).toHaveTextContent('تعذر الاتصال بالنظام')
  expect(alert).toHaveTextContent('قد تكون الفاتورة حُفظت قبل الخطأ')
  expect(button('حفظ الفاتورة')).toHaveFocus()

  answer = () => Response.json({ ...saved, debtAmount: '212.100', receiptNo: null })
  await save()
  await screen.findByText('حُفظت الفاتورة 1043')
  expect(sent).toHaveLength(2)
  expect(sent[1]).toEqual(sent[0])
})

it('keeps the key after an edit, and offers a new invoice when it was saved before', async () => {
  await open()
  await fill()
  await review()
  answer = () => new Response('Bad gateway', { status: 502 })
  await save()
  expect(await screen.findByRole('alert')).toHaveTextContent('قد تكون الفاتورة حُفظت قبل الخطأ')

  await click('تعديل')
  await retype(QUANTITY, '1')
  await review()
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  const detail = 'حُفظت هذه الفاتورة سابقًا برقم 1043 وبمحتوى مختلف، ولم يُحفظ التعديل.'
  answer = () => refusal(409, 'REQUEST_KEY_USED', detail)
  await save()
  const alert = await screen.findByRole('alert')
  expect(alert).toHaveTextContent(detail)
  expect(alert).not.toHaveTextContent('قد تكون')
  expect(sent[1].requestKey).toBe(sent[0].requestKey)

  await click('بدء فاتورة جديدة')
  expect(customerField()).toHaveValue('')
  answer = savedInvoice
  await fill()
  await review()
  await save()
  await screen.findByText('حُفظت الفاتورة 1043')
  expect(sent[2].requestKey).not.toBe(sent[0].requestKey)
})

it('shows a refusal of the server at its field, with everything typed', async () => {
  await open()
  await fill()
  await review()
  answer = () =>
    refusal(422, 'VALIDATION_FAILED', 'راجع الحقول', {
      'items[1].productId': 'هذه السلعة موقوفة. أزلها من الفاتورة',
      customerId: 'هذا الزبون موقوف. فعّله أو اختر زبونًا آخر',
    })
  await save()
  expect(await screen.findByText(/هذا الزبون موقوف/)).toBeInTheDocument()
  expect(customerField()).toHaveFocus()
  expect(customerField()).toHaveValue('سارة حداد، 0780000102')
  const row = screen.getByRole('row', { name: /أورنج/ })
  expect(within(row).getByText(/هذه السلعة موقوفة/)).toBeInTheDocument()

  await click(`إزالة ${card.name}`)
  expect(screen.queryByText(/هذه السلعة موقوفة/)).not.toBeInTheDocument()
})

it('goes to a stopped product when that is the only problem', async () => {
  await open()
  await fill()
  await review()
  answer = () =>
    refusal(422, 'VALIDATION_FAILED', 'راجع الحقول', { 'items[0].productId': 'هذه السلعة موقوفة' })
  await save()
  await waitFor(() => expect(screen.getByText('هذه السلعة موقوفة')).toHaveFocus())
})

it('stays in the review after any other refusal', async () => {
  await open()
  await fill()
  await review()
  answer = () => refusal(403, 'ACCESS_DENIED', 'لا تملك صلاحية لهذه العملية.')
  await save()
  const alert = await screen.findByRole('alert')
  expect(alert).toHaveTextContent('لا تملك صلاحية لهذه العملية.')
  expect(alert).not.toHaveTextContent('قد تكون')
})

// ---- from the account of a customer

const FROM = '/invoices/new?customer=8'

it('starts with the customer of the account, and leads back to it', async () => {
  await open(admin, FROM)
  await waitFor(() => expect(customerField()).toHaveValue('هبة ناصر، 0790000108'))
  expect(screen.getByRole('link', { name: 'العودة إلى حساب هبة ناصر' })).toHaveAttribute(
    'href',
    '/customers/8',
  )
  await scan('222')
  await review()
  await save()
  await screen.findByText(/حُفظت الفاتورة/)
  expect(sent[0].customerId).toBe(8)
  expect(screen.getByRole('link', { name: 'العودة إلى حساب هبة ناصر' })).toBeInTheDocument()

  // The menu opens an empty form
  await userEvent.click(screen.getByRole('link', { name: 'القائمة' }))
  // The router opens it a moment after the click
  await waitFor(() => expect(customerField()).toHaveValue(''))
  expect(screen.queryByRole('link', { name: /^العودة/ })).not.toBeInTheDocument()
})

it('asks for a past date for a stopped customer of an account', async () => {
  account = () => Response.json({ id: 8, fullName: 'هبة ناصر', phone: '0790000108', active: false })
  await open(admin, FROM)
  await waitFor(() => expect(customerField()).toHaveValue('هبة ناصر، 0790000108، موقوف'))
  expect(customerField()).toHaveAccessibleDescription(/اختر تاريخًا قبل اليوم/)
  setDate('2026-12-01')
  expect(customerField()).not.toHaveAccessibleDescription(/اختر تاريخًا قبل اليوم/)
})

it('does not ask for an account that is closed to the user, nor for a wrong number', async () => {
  await open({ ...admin, role: 'CUSTOM', permissions: ['INVOICES:view', 'INVOICES:create'] }, FROM)
  expect(customerField()).toHaveValue('')
  expect(asked).not.toContain('/api/customers/8')
  cleanup()
  await open(admin, '/invoices/new?customer=x')
  expect(customerField()).toHaveValue('')
})

it('says why the customer of the account did not open', async () => {
  account = () => new Response('', { status: 500 })
  await open(admin, FROM)
  expect(await screen.findByRole('alert')).toHaveTextContent('حدث خطأ في النظام')
  account = () => refusal(404, 'CUSTOMER_NOT_FOUND', 'الزبون غير موجود')
  await click('إعادة المحاولة')
  expect(await screen.findByText('الزبون غير موجود')).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'إعادة المحاولة' })).not.toBeInTheDocument()
})
