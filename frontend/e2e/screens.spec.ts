import type { Page } from '@playwright/test'
import {
  button,
  choose,
  field,
  INVOICE_REVIEW,
  PAYMENT_REVIEW,
  review,
  rowOf,
  sidewaysScroll,
} from './support/screens.ts'
import { expect, test } from './support/test.ts'

/** The project "mobile" is 360 pixels wide, and "desktop" is 1280. */
test('TC-37 no screen is wider than the display', async ({ page, admin }) => {
  test.setTimeout(120_000)
  // The longest name that the system takes, with a large amount
  const customer = await admin.addCustomer('عبدالرحمن '.repeat(9).trim())
  const product = await admin.addProduct('جهاز طويل الاسم '.repeat(5).trim(), '123456.789')
  const invoice = await admin.sell(customer, product)
  const receipt = await admin.pay(customer, '1000.000')
  const unpaid = await admin.sell(customer, product)
  const failures: string[] = []

  async function check(name: string) {
    await expect(page.getByText('جارٍ التحميل')).toHaveCount(0)
    // The letters of a page that is still waiting for its fonts have another width
    await page.evaluate(() => document.fonts.ready.then(() => undefined))
    const extra = await sidewaysScroll(page)
    if (extra > 0) failures.push(`${name}: ${extra} pixels`)
  }

  type Screen = [path: string, title: string | RegExp, open?: () => Promise<void>]
  const fillInvoice = async () => {
    await choose(page, 'أضف سلعة', product.name, product.name)
    await field(page, 'دفعة أولى (اختياري)').fill('1')
    await button(page, 'مراجعة الفاتورة').click()
    await expect(review(page, INVOICE_REVIEW)).toBeVisible()
  }
  const fillPayment = async () => {
    await field(page, 'المبلغ المدفوع (د.أ)').fill('100000')
    await button(page, 'مراجعة الدفعة').click()
    await expect(review(page, PAYMENT_REVIEW)).toBeVisible()
  }
  const report = (type: string) => `/reports?report=${type}&customerId=${customer.id}`
  const screens: Screen[] = [
    ['/', 'إجمالي الديون على الزبائن'],
    ['/customers', 'الزبائن', () => button(page, 'إضافة زبون').click()],
    [
      `/customers/${customer.id}`,
      customer.fullName,
      () => button(page, `تصحيح الإيصال R-${receipt.receiptNo}`).click(),
    ],
    [`/invoices?q=${customer.phone}`, 'الفواتير'],
    [`/invoices/new?customer=${customer.id}`, 'فاتورة جديدة', fillInvoice],
    // The page asks about the invoice above, which was not saved, and then lists it
    [
      '/invoices/drafts',
      'مسودات الفواتير',
      async () => {
        await button(page, 'حفظ كمسودة').click()
        await expect(rowOf(page, 'مسودات الفواتير', customer.fullName)).toBeVisible()
      },
    ],
    [
      `/invoices/${invoice.id}`,
      `فاتورة ${invoice.invoiceNo}`,
      () => button(page, `إلغاء الإيصال R-${receipt.receiptNo}`).click(),
    ],
    [`/invoices/${unpaid.id}/correct`, /تصحيح/],
    [`/payments/new?customer=${customer.id}`, 'تسجيل دفعة', fillPayment],
    ['/products', 'السلع', () => button(page, 'إضافة سلعة').click()],
    ['/categories', 'التصنيفات'],
    [report('customers'), 'التقارير'],
    [report('invoices'), 'التقارير'],
    [report('collection'), 'التقارير'],
    [report('ageing'), 'التقارير'],
    [report('customer-details'), 'التقارير'],
    ['/audit-log', 'سجل العمليات'],
    [
      '/users',
      'المستخدمون',
      async () => {
        await button(page, 'إضافة مستخدم').click()
        await page.getByRole('radio', { name: 'صلاحيات مخصصة' }).check()
      },
    ],
    ['/settings', 'الإعدادات'],
    ['/password', 'تغيير كلمة السر'],
    ['/no-such-page', 'الصفحة غير موجودة'],
  ]
  for (const [path, title, open] of screens) {
    await page.goto(path)
    await expect(page.getByRole('heading', { name: title, level: 1 })).toBeVisible()
    await settled(page)
    await check(path)
    if (!open) continue
    await open()
    await settled(page)
    await check(`${path}, with its form or question`)
  }
  expect(failures).toEqual([])
})

/** The answers of the server are on the page. */
const settled = (page: Page) => page.waitForLoadState('networkidle')
