import { daysAgo, paymentOf } from './support/api.ts'
import {
  button,
  cell,
  choose,
  fact,
  field,
  INVOICE_REVIEW,
  invoiceRow,
  money,
  PAYMENT_REVIEW,
  review,
  rowOf,
  rows,
} from './support/screens.ts'
import { expect, test } from './support/test.ts'

test('TC-05 more than what remains is refused, and the balance stays', async ({ page, admin }) => {
  const customer = await admin.addCustomer()
  await admin.sell(customer, await admin.addProduct('هاتف', '150.000'))

  await page.goto(`/payments/new?customer=${customer.id}`)
  await field(page, 'المبلغ المدفوع (د.أ)').fill('150.001')
  const problem = page.getByRole('alert').filter({ hasText: money('150.000') })
  await expect(problem).toContainText('المبلغ أكبر من المتبقي على الزبون')
  await button(page, 'مراجعة الدفعة').click()
  await expect(problem).toBeVisible()
  await expect(review(page, PAYMENT_REVIEW)).toBeHidden()

  const refusal = await admin.send('/api/payments', paymentOf(customer, '150.001'))
  expect(refusal.status()).toBe(422)
  expect(await refusal.json()).toMatchObject({ code: 'AMOUNT_EXCEEDS_BALANCE' })
  expect(await admin.balanceOf(customer)).toBe('150.000')
})

test('TC-27 TC-28 a payment goes only to the chosen invoice, and not above what remains on it', async ({
  page,
  admin,
}) => {
  const customer = await admin.addCustomer()
  // The older one would be paid first without a choice
  const older = await admin.sell(customer, await admin.addProduct('شاحن', '40.000'), daysAgo(20))
  const newer = await admin.sell(customer, await admin.addProduct('هاتف', '110.000'), daysAgo(10))

  await page.goto(`/payments/new?customer=${customer.id}`)
  await page.getByRole('radio', { name: 'أختار الفواتير بنفسي' }).check()
  await page.getByRole('checkbox', { name: `فاتورة ${newer.invoiceNo}` }).check()
  await field(page, 'المبلغ المدفوع (د.أ)').fill('120')
  await expect(page.getByText('المبلغ أكبر من المتبقي على الفواتير المختارة')).toBeVisible()
  await button(page, 'مراجعة الدفعة').click()
  await expect(review(page, PAYMENT_REVIEW)).toBeHidden()

  await field(page, 'المبلغ المدفوع (د.أ)').fill('50')
  await button(page, 'مراجعة الدفعة').click()
  await button(review(page, PAYMENT_REVIEW), 'حفظ الدفعة').click()
  await expect(page.getByText(`والمتبقي عليه ${money('100.000')}`)).toBeVisible()

  await page.goto(`/customers/${customer.id}`)
  const remainingOn = ({ invoiceNo }: typeof older) =>
    cell(invoiceRow(page, 'كل الفواتير', invoiceNo), 'المتبقي (د.أ)')
  await expect(remainingOn(older)).toHaveText('40.000')
  await expect(remainingOn(newer)).toHaveText('60.000')
})

test('TC-02 TC-26 TC-30 a lower price needs a confirmation, and the invoice keeps both prices', async ({
  page,
  admin,
}) => {
  const customer = await admin.addCustomer()
  const product = await admin.addProduct('سماعة', '25.000')

  await page.goto(`/invoices/new?customer=${customer.id}`)
  await choose(page, 'أضف سلعة', product.name, product.name)
  await field(page, `كمية ${product.name}`).fill('2')
  await field(page, `سعر ${product.name}`).fill('23')
  await button(page, 'مراجعة الفاتورة').click()
  const step = review(page, INVOICE_REVIEW)
  await expect(step).toContainText('متأكد أنك لا تريد البيع بالسعر الأصلي؟')
  await expect(step).toContainText(`خصم ${money('2.000')} للقطعة، ومجموعه ${money('4.000')}`)
  await expect(button(step, 'حفظ الفاتورة')).toBeHidden()
  expect(await admin.balanceOf(customer)).toBe('0.000')

  await button(step, 'نعم، احفظ بهذا السعر').click()
  await expect(page.getByText(`أُضيف ${money('46.000')} إلى دين`)).toBeVisible()
  await admin.setPrice(product, '9.000')

  await page.goto(`/customers/${customer.id}`)
  const line = rowOf(page, 'كل الفواتير', product.name)
  await expect(line).toContainText('فيها خصم')
  await line.getByRole('rowheader').getByRole('link').click()
  await expect(fact(page, 'مجموع الخصم')).toHaveText(money('4.000'))
  const item = rowOf(page, 'السلع في الفاتورة', product.name)
  await expect(cell(item, 'السعر وقت البيع (د.أ)')).toContainText('الأصلي 25.000')
  await expect(cell(item, 'المجموع (د.أ)')).toHaveText('46.000')
})

test('TC-23 TC-24 TC-35 what is entered late takes the place of its date, and tomorrow is refused', async ({
  page,
  admin,
}) => {
  const customer = await admin.addCustomer()
  const product = await admin.addProduct('هاتف', '150.000')
  await admin.sell(customer, product)
  const [sold, owed, tomorrow] = [daysAgo(40), daysAgo(60), daysAgo(-1)]
  const written = (date: string) => date.split('-').reverse().join('/')

  await page.goto(`/invoices/new?customer=${customer.id}`)
  await choose(page, 'أضف سلعة', product.name, product.name)
  await field(page, 'تاريخ الفاتورة').fill(tomorrow)
  await button(page, 'مراجعة الفاتورة').click()
  await expect(field(page, 'تاريخ الفاتورة')).toHaveAttribute('aria-invalid', 'true')
  await field(page, 'تاريخ الفاتورة').fill(sold)
  await button(page, 'مراجعة الفاتورة').click()
  await button(review(page, INVOICE_REVIEW), 'حفظ الفاتورة').click()
  await expect(page.getByRole('heading', { name: /^حُفظت الفاتورة/ })).toBeVisible()

  await page.goto(`/customers/${customer.id}`)
  await button(page, 'إضافة دين قديم').click()
  await field(page, 'المبلغ المتبقي (د.أ)').fill('40')
  await field(page, 'تاريخ الدين').fill(owed)
  await button(page, 'حفظ الدين القديم').click()
  await expect(page.getByText(`أُضيف دين قديم بقيمة ${money('40.000')}`)).toBeVisible()

  // From the oldest: the debt, the late sale, and the sale that was entered first
  const statement = rows(page, 'كشف الحساب')
  await expect(statement).toHaveCount(3)
  for (const [i, date, balance] of [
    [0, owed, '40.000'],
    [1, sold, '190.000'],
    [2, daysAgo(0), '340.000'],
  ] as const) {
    await expect(cell(statement.nth(i), 'التاريخ')).toHaveText(written(date))
    await expect(cell(statement.nth(i), 'الرصيد بعدها (د.أ)')).toHaveText(balance)
  }
  await page.goto('/customers')
  await field(page, 'بحث في الزبائن').fill(customer.phone)
  await expect(cell(rowOf(page, 'الزبائن', customer.fullName), 'عدد الفواتير')).toHaveText('2')

  // The late sale was entered today, whatever its date
  type Log = { items: { createdAt: string; newValues: { invoiceDate?: string } }[] }
  const { items } = await admin.get<Log>(
    `/api/audit-logs?q=${encodeURIComponent(customer.fullName)}`,
  )
  const late = items.find(({ newValues }) => newValues?.invoiceDate === sold)
  expect(Date.now() - Date.parse(late?.createdAt ?? '')).toBeLessThan(10 * 60 * 1000)
})
