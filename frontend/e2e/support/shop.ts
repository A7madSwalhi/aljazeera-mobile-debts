import { randomUUID } from 'node:crypto'
import { cash, daysAgo, saleOf, type Api, type Invoice, type Receipt } from './api.ts'

/** The longest texts and the largest amounts that the system takes. All of it is invented. */

export const LONG_REASON = 'سبب طويل جدًا لأن المبلغ كتب خطأ '.repeat(9).trim()
const LONG_NOTE = 'صفحة 12 في الدفتر القديم '.repeat(19).trim()
/** Also without a space, where a line can break only inside the word. */
const ONE_WORD = 'عبد'.repeat(30)
/** 50 letters, and ten names of 50 letters */
export const LONG_BRAND = 'Marka'.repeat(10)
const LONG_NAMES = Array.from({ length: 10 }, (_, no) =>
  `${no}${'ماركة '.repeat(8)}`.padEnd(50, 'م'),
).join('، ')
const LARGEST = '999999999.999'

export type Shop = Awaited<ReturnType<typeof openShop>>

/** Customers, products and invoices for the pages that are never empty in a real shop. */
export async function openShop(admin: Api) {
  const customer = await admin.addCustomer('عبدالرحمن '.repeat(9).trim())
  const largest = await admin.addCustomer(ONE_WORD)
  const newcomer = await admin.addCustomer('زبون بلا حركات')
  const stopped = await admin.addCustomer('زبون موقوف')
  await admin.change(`/api/customers/${stopped.id}/status`, { active: false })

  // 200 letters with the number that addProduct adds
  const product = await admin.addProduct('جهاز طويل الاسم '.repeat(11).trim(), '123456.789')
  const cheap = await admin.addProduct('شاحن', '10.000')
  const dearest = await admin.addProduct('سلعة'.repeat(40), LARGEST, LONG_BRAND)
  await nameBrand(admin, LONG_BRAND, LONG_NAMES)
  const stoppedProduct = await admin.addProduct('سلعة موقوفة', '10.000')

  const voidInvoice = ({ id }: Invoice) =>
    admin.change(`/api/invoices/${id}/void`, { reason: LONG_REASON })
  const voidPayment = ({ id }: Receipt) =>
    admin.change(`/api/payments/${id}/void`, { reason: LONG_REASON })

  /** A discount, a date to pay and a first payment: all that an invoice can show. */
  const full = await admin.change<Invoice>('/api/invoices', {
    ...saleOf(customer, product),
    dueDate: daysAgo(-30),
    firstPayment: cash('1000.125'),
    items: [
      { productId: product.id, quantity: 3, unitPrice: '100000.125', listPrice: product.price },
      { productId: cheap.id, quantity: 1, unitPrice: cheap.price, listPrice: cheap.price },
    ],
    confirmed: ['PRICE_DIFFERS'],
  })
  const unpaid = await admin.sell(customer, product)
  const voided = await admin.sell(customer, product)
  await voidInvoice(voided)
  const wrong = await admin.sell(customer, product, daysAgo(40))
  const replacement = await admin.change<Invoice>(`/api/invoices/${wrong.id}/correct`, {
    reason: LONG_REASON,
    replacement: { ...saleOf(customer, product), invoiceDate: undefined, dueDate: daysAgo(10) },
  })
  const oldDebt = await admin.change<Invoice>(`/api/customers/${customer.id}/opening-balances`, {
    requestKey: randomUUID(),
    amount: '98765.432',
    date: daysAgo(400),
    notes: LONG_NOTE,
  })
  // The first of them goes to several invoices
  const receipt = await admin.pay(customer, '250000.500')
  await voidPayment(await admin.pay(customer, '777.250'))
  const largestInvoice = await admin.sell(largest, dearest)

  return {
    customer,
    largest,
    newcomer,
    stopped,
    product,
    cheap,
    dearest,
    stoppedProduct,
    full,
    unpaid,
    voided,
    wrong,
    replacement,
    oldDebt,
    receipt,
    largestInvoice,
  }
}

/** The settings that a page has open are then outdated, as after a change of another ADMIN. */
export async function nameBrand(admin: Api, brand: string, names: string) {
  type Line = { brand: string; version: number }
  const line = (await admin.get<Line[]>('/api/brand-names')).find((one) => one.brand === brand)
  const change = { brand, names, version: line?.version }
  await admin.change('/api/brand-names', { brands: [change] }, 'PUT')
}

/** With everything that may have changed when somebody opens it again. */
export async function addDraft(admin: Api, { customer, cheap, stoppedProduct, product }: Shop) {
  const line = (productId: number, price: string) => ({
    productId,
    quantity: '2',
    unitPrice: price,
    listPrice: price,
  })
  const { id } = await admin.change<{ id: number }>('/api/invoices/drafts', {
    requestKey: randomUUID(),
    version: null,
    customerId: customer.id,
    items: [
      line(product.id, product.price),
      line(cheap.id, '9.000'),
      line(stoppedProduct.id, stoppedProduct.price),
    ],
  })
  await admin.setPrice(cheap, '11.500')
  await admin.change(`/api/products/${stoppedProduct.id}/status`, { active: false })
  return id
}
