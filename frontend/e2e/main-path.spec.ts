import { newCustomerDetails, newProductName } from './support/api.ts'
import { expectEverywhere, readShopTotals, type Account } from './support/balances.ts'
import {
  button,
  cell,
  choose,
  fact,
  field,
  idIn,
  INVOICE_REVIEW,
  invoiceRow,
  link,
  money,
  openSection,
  PAYMENT_REVIEW,
  review,
  rowOf,
} from './support/screens.ts'
import { expect, test } from './support/test.ts'

test('TC-03 TC-06 TC-10 TC-11 TC-15 TC-17 TC-33 every screen shows the same balance from the sale to the settlement', async ({
  page,
  admin,
}) => {
  // Seven times over every screen
  test.setTimeout(240_000)
  const before = await readShopTotals(page)
  const buyer = newCustomerDetails()
  const phoneName = newProductName('هاتف')
  const chargerName = newProductName('شاحن')
  const category = (await admin.ordinaryCategory()).name
  const customer = { ...buyer, id: 0 }
  const receipts: Record<'wrong' | 'right', number> = { wrong: 0, right: 0 }

  await test.step('a new customer and two new products', async () => {
    await openSection(page, 'الزبائن')
    await button(page, 'إضافة زبون').click()
    await field(page, 'اسم الزبون').fill(buyer.fullName)
    await field(page, 'رقم الهاتف').fill(buyer.phone)
    await button(page, 'حفظ الزبون').click()
    await expect(page.getByText(`أُضيف ${buyer.fullName}`)).toBeVisible()
    await field(page, 'بحث في الزبائن').fill(buyer.phone)
    customer.id = idIn(await link(page, buyer.fullName).getAttribute('href'))

    await openSection(page, 'السلع')
    for (const [name, price] of [
      [phoneName, '250'],
      [chargerName, '5'],
    ]) {
      await button(page, 'إضافة سلعة').click()
      await field(page, 'اسم السلعة').fill(name)
      await field(page, 'التصنيف').selectOption(category)
      await field(page, 'سعر البيع (د.أ)').fill(price)
      await button(page, 'حفظ السلعة').click()
      await expect(page.getByText(`أُضيفت ${name}`)).toBeVisible()
    }
  })

  const account: Account = {
    customer,
    remaining: '200.000',
    invoiced: '260.000',
    paid: '60.000',
    invoiceCount: 1,
    invoice: { id: 0, no: 0, total: '260.000', remaining: '200.000', status: 'مدفوعة جزئيًا' },
  }

  await test.step('TC-03 a sale of 260.000 with a first payment of 60.000', async () => {
    await openSection(page, 'فاتورة جديدة')
    await choose(page, 'الزبون', buyer.phone, buyer.fullName)
    await choose(page, 'أضف سلعة', phoneName, phoneName)
    await choose(page, 'أضف سلعة', chargerName, chargerName)
    await field(page, `كمية ${chargerName}`).fill('2')
    await field(page, 'دفعة أولى (اختياري)').fill('60')
    await button(page, 'مراجعة الفاتورة').click()
    const step = review(page, INVOICE_REVIEW)
    await expect(step).toContainText(`مجموع الفاتورة ${money('260.000')}`)
    await expect(step).toContainText(`يُسجل دينًا${money('200.000')}`)
    await button(step, 'حفظ الفاتورة').click()

    const saved = page.getByRole('heading', { name: /^حُفظت الفاتورة \d+$/ })
    account.invoice.no = idIn(await saved.textContent())
    await page.goto(`/customers/${customer.id}`)
    const number = link(page.getByRole('table', { name: 'كل الفواتير' }), `${account.invoice.no}`)
    account.invoice.id = idIn(await number.getAttribute('href'))
    await expectEverywhere(page, before, account)
  })

  await test.step('a payment of 50.000 from the list of the debtors', async () => {
    await openSection(page, 'المدينون')
    await field(page, 'بحث في المدينين').fill(buyer.phone)
    await link(page, `تسجيل دفعة من ${buyer.fullName}`).click()
    await field(page, 'المبلغ المدفوع (د.أ)').fill('50')
    await button(page, 'مراجعة الدفعة').click()
    const step = review(page, PAYMENT_REVIEW)
    await expect(fact(step, 'الرصيد الآن')).toHaveText(money('200.000'))
    await expect(fact(step, 'الرصيد بعد الحفظ')).toHaveText(money('150.000'))
    await button(step, 'حفظ الدفعة').click()

    const saved = page.getByRole('heading', { name: /^حُفظت الدفعة، إيصال R-\d+$/ })
    receipts.wrong = idIn(await saved.textContent())
    await expect(page.getByText(`والمتبقي عليه ${money('150.000')}`)).toBeVisible()

    Object.assign(account, { remaining: '150.000', paid: '110.000' })
    account.invoice.remaining = '150.000'
    await expectEverywhere(page, before, account)
  })

  await test.step('TC-15 the 50.000 is corrected to 5.000', async () => {
    await page.goto(`/customers/${customer.id}`)
    await button(page, `تصحيح الإيصال R-${receipts.wrong}`).click()
    await field(page, 'المبلغ الصحيح (د.أ)').fill('5')
    await field(page, 'سبب التصحيح').fill('خطأ في المبلغ')
    await button(page, 'مراجعة التصحيح').click()
    const step = review(page, PAYMENT_REVIEW)
    await expect(fact(step, 'الرصيد الآن')).toHaveText(money('150.000'))
    await expect(fact(step, 'الرصيد بعد التصحيح')).toHaveText(money('195.000'))
    await button(step, 'تأكيد التصحيح').click()
    await expect(page.getByText(`رصيد ${buyer.fullName} الآن ${money('195.000')}`)).toBeVisible()

    // Both stay, and each names the other
    const payments = page.getByRole('table', { name: 'كل الدفعات' })
    const [right, wrong] = [
      payments.getByRole('row').filter({ hasText: `بدل R-${receipts.wrong}` }),
      payments.getByRole('row').filter({ hasText: 'ملغاة: خطأ في المبلغ' }),
    ]
    await expect(cell(right, 'القيمة (د.أ)')).toHaveText('5.000')
    await expect(cell(wrong, 'القيمة (د.أ)')).toHaveText('50.000')
    const receipt = (await right.getByRole('rowheader').textContent()) ?? ''
    receipts.right = Number(/^R-(\d+)/.exec(receipt)?.[1])
    await expect(wrong).toContainText(`البديل R-${receipts.right}`)

    Object.assign(account, { remaining: '195.000', paid: '65.000' })
    account.invoice.remaining = '195.000'
    await expectEverywhere(page, before, account)
  })

  await test.step('a second sale, of 5.000', async () => {
    await page.goto(`/customers/${customer.id}`)
    // Not the one in the menu, which does not know the customer
    await link(page.getByRole('main'), 'فاتورة جديدة').click()
    await choose(page, 'أضف سلعة', chargerName, chargerName)
    await button(page, 'مراجعة الفاتورة').click()
    await button(review(page, INVOICE_REVIEW), 'حفظ الفاتورة').click()
    await expect(page.getByText(`أُضيف ${money('5.000')} إلى دين ${buyer.fullName}`)).toBeVisible()

    Object.assign(account, { remaining: '200.000', invoiced: '265.000', invoiceCount: 2 })
    await expectEverywhere(page, before, account)
  })

  await test.step('TC-11 an invoice with payments is not voided', async () => {
    await page.goto(`/invoices/${account.invoice.id}`)
    await button(page, 'إلغاء الفاتورة').click()
    // A new shop also has a warning about its first backup
    await expect(page.getByRole('alert').filter({ hasText: 'عليها دفعات' })).toBeVisible()
    await expect(page.getByRole('dialog')).toBeHidden()
    // Nor by a request without the page
    const refusal = await admin.send(`/api/invoices/${account.invoice.id}/void`, { reason: 'خطأ' })
    expect(refusal.status()).toBe(422)
    expect(await refusal.json()).toMatchObject({ code: 'INVOICE_HAS_PAYMENTS' })
  })

  await test.step('the second invoice is voided', async () => {
    await page.goto(`/customers/${customer.id}`)
    const line = rowOf(page, 'كل الفواتير', chargerName).filter({ hasNotText: phoneName })
    const number = line.getByRole('rowheader').getByRole('link')
    const invoiceNo = Number(await number.textContent())
    await number.click()
    await button(page, 'إلغاء الفاتورة').click()
    const dialog = page.getByRole('dialog', { name: /^إلغاء الفاتورة \d+؟$/ })
    await field(dialog, 'سبب الإلغاء').fill('رجع الزبون عن الشراء')
    await button(dialog, 'نعم، تأكيد الإلغاء').click()
    await expect(page.getByText(`رصيد ${buyer.fullName} الآن ${money('195.000')}`)).toBeVisible()
    await expect(page.getByText('ملغاة', { exact: true })).toBeVisible()
    await link(page, 'كل الفواتير').click()
    await field(page, 'بحث').fill(String(invoiceNo))
    const listed = invoiceRow(page, 'الفواتير', invoiceNo)
    await expect(cell(listed, 'الحالة')).toHaveText('ملغاة')
    await expect(cell(listed, 'المتبقي (د.أ)')).toHaveText('لا يُحسب')

    Object.assign(account, { remaining: '195.000', invoiced: '260.000', invoiceCount: 1 })
    await expectEverywhere(page, before, account)
  })

  await test.step('TC-10 the payment of 5.000 is voided', async () => {
    await page.goto(`/invoices/${account.invoice.id}`)
    await button(page, `إلغاء الإيصال R-${receipts.right}`).click()
    const dialog = page.getByRole('dialog', { name: `إلغاء الإيصال R-${receipts.right}؟` })
    await expect(fact(dialog, 'الرصيد بعد الإلغاء')).toHaveText(money('200.000'))
    await field(dialog, 'سبب الإلغاء').fill('لم يدفع')
    await button(dialog, 'نعم، تأكيد الإلغاء').click()
    await expect(page.getByText(`رصيد ${buyer.fullName} الآن ${money('200.000')}`)).toBeVisible()
    await expect(rowOf(page, 'الدفعات', 'ملغاة: لم يدفع')).toContainText(`R-${receipts.right}`)

    Object.assign(account, { remaining: '200.000', paid: '60.000' })
    account.invoice.remaining = '200.000'
    await expectEverywhere(page, before, account)
  })

  await test.step('TC-06 the rest is paid in full', async () => {
    await page.goto(`/invoices/${account.invoice.id}`)
    await link(page, 'تسجيل دفعة').click()
    await button(page, 'سداد كامل').click()
    await expect(field(page, 'المبلغ المدفوع (د.أ)')).toHaveValue('200.000')
    await button(page, 'مراجعة الدفعة').click()
    await button(review(page, PAYMENT_REVIEW), 'حفظ الدفعة').click()
    await expect(page.getByText(`والمتبقي عليه ${money('0.000')}`)).toBeVisible()

    Object.assign(account, { remaining: '0.000', paid: '260.000' })
    Object.assign(account.invoice, { remaining: '0.000', status: 'مسددة' })
    await expectEverywhere(page, before, account)
  })

  await test.step('TC-17 the log has every one of these operations', async () => {
    type Line = { entityType: string; action: string }
    const { items } = await admin.get<{ items: Line[] }>(
      `/api/audit-logs?size=100&q=${encodeURIComponent(buyer.fullName)}`,
    )
    const operations = items.map(({ entityType, action }) => `${entityType} ${action}`)
    // The two of the correction have the same moment, so their order says nothing
    expect(operations.sort()).toEqual([
      'CUSTOMER CREATE',
      'INVOICE CREATE',
      'INVOICE CREATE',
      'INVOICE VOID',
      'PAYMENT CORRECT',
      // The first payment, the wrong one, its replacement, and the settlement
      'PAYMENT CREATE',
      'PAYMENT CREATE',
      'PAYMENT CREATE',
      'PAYMENT CREATE',
      'PAYMENT VOID',
    ])
  })
})
