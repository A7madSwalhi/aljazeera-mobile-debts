import type { Locator, Page } from '@playwright/test'
import { ADMIN, daysAgo, PASSWORD, TEMPORARY_PASSWORD } from './support/api.ts'
import { watch } from './support/layout.ts'
import {
  button,
  choose,
  field,
  INVOICE_REVIEW,
  link,
  openSection,
  PAYMENT_REVIEW,
  review,
  rowOf,
} from './support/screens.ts'
import {
  addDraft,
  LONG_BRAND,
  LONG_REASON,
  nameBrand,
  openShop,
  type Shop,
} from './support/shop.ts'
import { expect, pageWithoutSession, test } from './support/test.ts'

/**
 * TC-37: every screen and its main states, at every size of support/layout.ts. The page is opened
 * once and resized, so the project "screens" runs these tests, and "desktop" and "mobile" do not.
 */
test.describe.configure({ timeout: 300_000 })

let shop: Shop
test.beforeAll(async ({ admin }) => {
  shop = await openShop(admin)
})

const NOTHING = 'qqqqqq'
const heading = (page: Page, name: string | RegExp) =>
  page.getByRole('heading', { name, level: 1, exact: typeof name === 'string' })
const table = (page: Page, name: string) => page.getByRole('table', { name, exact: true })
const problem = (scope: Page | Locator, text: string | RegExp) =>
  scope.getByRole('alert').filter({ hasText: text })
const question = (page: Page, name: string | RegExp) => page.getByRole('dialog', { name })

/** The server does not answer. Only until the end of the state, so call it again for the next. */
async function whileOffline(page: Page, path: string, look: () => Promise<void>) {
  await page.route(path, (route) => route.abort())
  await look()
  await page.unroute(path)
}
/** Written by the browser for a request that whileOffline stopped. */
const OFFLINE = /net::ERR_FAILED/
const refused = (status: number) => new RegExp(`the server responded with a status of ${status} `)

/** The answer of the server without its lines, as in a shop that starts today. */
const empty = (page: Page, path: string) =>
  page.route(path, async (route) => {
    const response = await route.fetch()
    await route.fulfill({ response, json: { ...(await response.json()), items: [], total: 0 } })
  })

test('TC-37 the pages before the menu', async ({ browser, addUser }) => {
  const page = await pageWithoutSession(browser)
  const look = await watch(page)
  // How the page learns that nobody is signed in
  const nobody = { expected: refused(401) }

  await page.goto('/login')
  await look('the login', button(page, 'دخول'), nobody)
  await button(page, 'دخول').click()
  await look('the login without a name', problem(page, 'أدخل اسم المستخدم'))
  await field(page, 'اسم المستخدم').fill('e2e-nobody')
  await field(page, 'كلمة السر').fill(PASSWORD)
  await button(page, 'دخول').click()
  await look('a refused login', page.getByRole('alert'), { expected: refused(422) })

  // Only an empty database has this page, and first-setup.ts has already used it
  await page.route('**/api/setup', (route) =>
    route.request().method() === 'GET'
      ? route.fulfill({ json: { required: true } })
      : route.fulfill({ status: 204 }),
  )
  await page.goto('/setup')
  await look('the first setup', button(page, 'إنشاء الحساب'), nobody)
  await button(page, 'إنشاء الحساب').click()
  await look('the first setup with errors', page.getByRole('alert'))
  await field(page, 'الاسم').fill(ADMIN.fullName)
  await field(page, 'اسم المستخدم بالإنجليزية').fill(ADMIN.username)
  await field(page, 'كلمة السر').fill(PASSWORD)
  await field(page, 'تأكيد كلمة السر').fill(PASSWORD)
  await button(page, 'إنشاء الحساب').click()
  await look('the first account', page.getByText('تم إنشاء الحساب بصلاحية كاملة'))
  await page.unroute('**/api/setup')

  await whileOffline(page, '**/api/auth/me', async () => {
    await page.goto('/')
    await look('a system that does not answer', page.getByRole('alert'), { expected: OFFLINE })
  })

  const { username } = await addUser({ role: 'VIEWER' })
  await page.goto('/login')
  await field(page, 'اسم المستخدم').fill(username)
  await field(page, 'كلمة السر').fill(TEMPORARY_PASSWORD)
  await button(page, 'دخول').click()
  await look('a temporary password', heading(page, 'تغيير كلمة السر'), nobody)
  await button(page, 'حفظ كلمة السر').click()
  await look('a new password with errors', page.getByRole('alert'))
  await field(page, 'كلمة السر الحالية').fill(TEMPORARY_PASSWORD)
  await field(page, 'كلمة السر الجديدة').fill(PASSWORD)
  await field(page, 'تأكيد كلمة السر').fill(PASSWORD)
  await button(page, 'حفظ كلمة السر').click()
  await look('a changed password', link(page, 'متابعة إلى النظام'))

  // The session ends while the page is open
  await link(page, 'متابعة إلى النظام').click()
  await expect(heading(page, 'إجمالي الديون على الزبائن')).toBeVisible()
  await page.context().clearCookies()
  await page.reload()
  await look('an ended session', problem(page, 'انتهت الجلسة'), nobody)
  await page.context().close()
})

test('TC-37 the debtors, the menu and the messages of the layout', async ({ page, signInAs }) => {
  const look = await watch(page)
  const search = field(page, 'بحث في المدينين')
  await page.goto('/')
  await look('the debtors', table(page, 'المدينون'))
  await search.fill(shop.customer.phone)
  await look('a debtor with a long name', rowOf(page, 'المدينون', shop.customer.fullName))
  await search.fill(shop.largest.phone)
  await look('the largest debt', rowOf(page, 'المدينون', shop.largest.fullName))
  await search.fill(NOTHING)
  await look('no such debtor', page.getByText('لا يوجد زبون مطابق'))

  await empty(page, '**/api/debtors*')
  await page.goto('/')
  await look('no debts', page.getByText('لا توجد ديون على الزبائن.'))
  await page.unroute('**/api/debtors*')
  await whileOffline(page, '**/api/debtors*', async () => {
    await page.goto('/')
    await look('debtors that do not arrive', button(page, 'إعادة المحاولة'), { expected: OFFLINE })
  })

  await page.route('**/api/backups/status', (route) =>
    route.fulfill({
      json: { lastSuccessAt: null, problem: 'LAST_FAILED', reason: 'القرص ممتلئ' },
    }),
  )
  await page.goto('/')
  await look('a warning about the backups', problem(page, 'فشلت آخر نسخة احتياطية'))
  await page.unroute('**/api/backups/status')

  await page.route('**/api/checks', (route) =>
    route.fulfill({
      json: {
        books: {
          checkedAt: '2026-12-27T06:00:00Z',
          failed: false,
          differences: [
            {
              kind: 'PAYMENT_ALLOCATIONS',
              count: 12,
              first: [{ id: 8, number: 1003, customerId: 5, customerName: 'محمد العلي' }],
            },
          ],
        },
        // An hour before the clock of the browser
        clock: {
          now: new Date(Date.now() - 3_600_000).toISOString(),
          lastOperationAt: new Date().toISOString(),
          behind: true,
        },
      },
    }),
  )
  await page.goto('/')
  await look('a warning about the amounts and the clock', page.getByText('R-1003'))
  await page.unroute('**/api/checks')

  await page.goto('/no-such-page')
  await look('no such page', heading(page, 'الصفحة غير موجودة'))

  // From 1180 pixels it is always open, as in all the states above
  const narrow = await page.context().newPage()
  const lookAtMenu = await watch(narrow, { width: 1024, height: 768 })
  await narrow.goto('/')
  await button(narrow, 'القائمة').click()
  await lookAtMenu('the open menu', button(narrow, 'خروج'), { only: ({ width }) => width < 1180 })

  const viewer = await signInAs({ role: 'VIEWER' })
  const lookAsViewer = await watch(viewer.page)
  await viewer.page.goto('/settings')
  await lookAsViewer('a page without permission', heading(viewer.page, 'لا تملك صلاحية'))
  await viewer.page.goto(`/customers/${shop.customer.id}`)
  await lookAsViewer('an account without buttons', table(viewer.page, 'كشف الحساب'))

  const seller = await signInAs({ role: 'CUSTOM', permissions: ['CUSTOMERS:view', 'REPORTS:view'] })
  const lookAsSeller = await watch(seller.page)
  await seller.page.goto(`/customers/${shop.customer.id}`)
  await lookAsSeller('an account without its statement', seller.page.getByText('يظهر الكشف لمن'))
  await seller.page.goto('/reports?report=invoices')
  await lookAsSeller('a closed report', seller.page.getByText('لا تملك صلاحية لهذا التقرير'))
})

test('TC-37 the customers and their accounts', async ({ page }) => {
  const look = await watch(page)
  const { customer, largest, newcomer, stopped, receipt } = shop
  const search = field(page, 'بحث في الزبائن')
  await page.goto('/customers')
  await look('the customers', table(page, 'الزبائن'))
  await search.fill(NOTHING)
  await look('no such customer', page.getByText('لا يوجد زبون مطابق.'))

  await button(page, 'إضافة زبون').click()
  await button(page, 'حفظ الزبون').click()
  await look('a new customer with errors', page.getByRole('alert'))
  await field(page, 'اسم الزبون').fill(newcomer.fullName)
  await field(page, 'رقم الهاتف').fill(newcomer.phone)
  await field(page, 'دين قديم من الدفتر (اختياري)').fill('123456.789')
  await field(page, 'تاريخ الدين القديم').fill(daysAgo(30))
  await button(page, 'حفظ الزبون').click()
  await look('a repeated phone', button(page, 'حفظ رغم التكرار'), { expected: refused(409) })

  const edit = async ({ fullName, phone }: Shop['customer']) => {
    await page.goto('/customers')
    await search.fill(phone)
    await button(page, `تعديل ${fullName}`).click()
  }
  await edit(customer)
  await look('an edit of a customer with a debt', page.getByText('لا يمكن إيقافه لأن عليه'))
  await edit(newcomer)
  await button(page, 'إيقاف الزبون').click()
  await look('the question before stopping', button(page, 'نعم، أوقفه'))

  await empty(page, '**/api/customers?*')
  await page.goto('/customers')
  await look('no customers', page.getByText('لا يوجد زبائن بعد.'))
  await page.unroute('**/api/customers?*')

  await page.goto(`/customers/${customer.id}`)
  await look('an account with everything', table(page, 'كشف الحساب'))
  await button(page, 'إضافة دين قديم').click()
  await button(page, 'حفظ الدين القديم').click()
  await look('an old debt with errors', field(page, 'المبلغ المتبقي (د.أ)'))
  await page.goto(`/customers/${customer.id}`)
  const correct = button(page, `تصحيح الإيصال R-${receipt.receiptNo}`)
  await correct.click()
  await button(page, 'مراجعة التصحيح').click()
  await look('a correction of a payment with errors', field(page, 'سبب التصحيح'))
  await field(page, 'المبلغ الصحيح (د.أ)').fill('123456.789')
  await field(page, 'سبب التصحيح').fill(LONG_REASON.slice(0, 290))
  await button(page, 'مراجعة التصحيح').click()
  await look('the review of a corrected payment', button(page, 'تأكيد التصحيح'))
  await page.goto(`/customers/${customer.id}`)
  await button(page, `إلغاء الإيصال R-${receipt.receiptNo}`).click()
  await button(page, 'نعم، تأكيد الإلغاء').click()
  await look('the question before voiding a payment', problem(question(page, /إلغاء الإيصال/), /./))

  await page.goto(`/customers/${largest.id}`)
  await look('the largest account', table(page, 'كشف الحساب'))
  await page.goto(`/customers/${newcomer.id}`)
  await look('an account without movements', page.getByText('لا توجد حركات.'))
  await page.goto(`/customers/${stopped.id}`)
  await look('a stopped account', page.getByText('الزبون موقوف، وحسابه وكشفه محفوظان.'))
  await page.goto('/customers/999999999')
  await look('no such account', page.getByRole('alert'), { expected: refused(404) })
})

test('TC-37 the invoices', async ({ page }) => {
  const look = await watch(page)
  const { customer, full, unpaid, voided, replacement, oldDebt, largestInvoice, receipt } = shop
  const invoices = table(page, 'الفواتير')
  await page.goto('/invoices')
  await look('the invoices', invoices)
  await page.goto(`/invoices?q=${customer.phone}`)
  await look('the invoices of a long name', rowOf(page, 'الفواتير', customer.fullName))
  await page.goto(`/invoices?q=${largestInvoice.invoiceNo}`)
  await look('the largest invoice in the list', rowOf(page, 'الفواتير', '999999999.999'))
  await page.goto('/invoices?status=VOIDED')
  await look('the voided invoices', invoices)
  await page.goto(`/invoices?period=BETWEEN&from=${daysAgo(1)}&to=${daysAgo(5)}`)
  await look('a period that ends before it starts', page.locator('[aria-invalid]'), {
    expected: refused(422),
  })
  await page.goto(`/invoices?q=${NOTHING}`)
  await look('no such invoice', page.getByText('لا توجد فاتورة مطابقة'))
  await empty(page, '**/api/invoices?*')
  await page.goto('/invoices')
  await look('no invoices', page.getByText('لا توجد فواتير بعد.'))
  await page.unroute('**/api/invoices?*')

  await page.goto(`/invoices/${full.id}`)
  await look('an invoice with everything', table(page, 'الدفعات'))
  await button(page, 'إلغاء الفاتورة').click()
  await look('an invoice with payments is not voided', page.getByRole('main').getByRole('alert'))
  await button(page, 'تنزيل PDF للطباعة').click()
  await look('a printed invoice', page.getByText('نُزّل الملف.'))
  await whileOffline(page, '**/api/payments/*/pdf', async () => {
    await page.getByRole('button', { name: `للإيصال R-${receipt.receiptNo}` }).click()
    await look('a receipt that is not printed', problem(page, /./), { expected: OFFLINE })
  })
  await page.goto(`/invoices/${largestInvoice.id}`)
  await look('the largest invoice', table(page, 'السلع في الفاتورة'))
  await page.goto(`/invoices/${voided.id}`)
  await look('a voided invoice', heading(page, `فاتورة ${voided.invoiceNo}`))
  await page.goto(`/invoices/${shop.wrong.id}`)
  await look('a corrected invoice', link(page, `فاتورة ${replacement.invoiceNo}`))
  await page.goto(`/invoices/${replacement.id}`)
  await look('the invoice that replaced it', link(page, `فاتورة ${shop.wrong.invoiceNo}`))
  await page.goto(`/invoices/${oldDebt.id}`)
  await look('an old debt', heading(page, `دين قديم ${oldDebt.invoiceNo}`))
  await page.goto('/invoices/999999999')
  await look('no such invoice page', page.getByRole('alert'), { expected: refused(404) })

  await page.goto(`/invoices/${unpaid.id}`)
  await button(page, 'إلغاء الفاتورة').click()
  const dialog = question(page, `إلغاء الفاتورة ${unpaid.invoiceNo}؟`)
  await button(dialog, 'نعم، تأكيد الإلغاء').click()
  await look('the question before voiding', dialog.getByRole('alert'))
  await whileOffline(page, '**/void', async () => {
    await field(dialog, 'سبب الإلغاء').fill(LONG_REASON.slice(0, 290))
    await button(dialog, 'نعم، تأكيد الإلغاء').click()
    await look('a void that did not arrive', problem(dialog, /./), { expected: OFFLINE })
  })

  await page.goto(`/invoices/${unpaid.id}/correct`)
  await look('a correction', field(page, 'سبب التصحيح'))
  await button(page, 'مراجعة الفاتورة').click()
  await look('a correction without a reason', page.locator('[aria-invalid]'))
  await field(page, 'سبب التصحيح').fill(LONG_REASON.slice(0, 290))
  await button(page, 'مراجعة الفاتورة').click()
  await look('the review of a correction', button(page, 'تأكيد التصحيح'))
  await page.goto(`/invoices/${oldDebt.id}/correct`)
  await look('an old debt is not corrected', problem(page, 'الدين القديم لا يُصحح'))
})

/** Without the question about the invoice that the last state left on the page. */
async function openAnew(page: Page, path: string) {
  await page.evaluate(() => sessionStorage.removeItem('unsaved-invoices'))
  await page.goto(path)
}

test('TC-37 a new invoice', async ({ page }) => {
  const look = await watch(page)
  const { customer, largest, stopped, product, cheap, dearest } = shop
  const find = (label: string) => page.getByRole('combobox', { name: label, exact: true })
  const withLines = async () => {
    await openAnew(page, `/invoices/new?customer=${customer.id}`)
    for (const { name } of [product, cheap]) await choose(page, 'أضف سلعة', name, name)
  }
  await page.goto('/invoices/new')
  await look('an empty invoice', button(page, 'مراجعة الفاتورة'))
  await button(page, 'مراجعة الفاتورة').click()
  await look('an invoice with errors', page.locator('[aria-invalid]'))
  await find('الزبون').fill('عبدالرحمن')
  await look('customers to choose from', page.getByRole('option'))
  await find('الزبون').fill(NOTHING)
  await look('no customer to choose', page.getByText('لا يوجد زبون مطابق.'))
  await find('أضف سلعة').fill('جهاز طويل الاسم')
  await look('products to choose from', page.getByRole('option'))
  await find('أضف سلعة').fill(NOTHING)
  await look('no product to choose', page.getByText('لا توجد سلعة مطابقة.'))
  await button(page, 'زبون جديد').click()
  await button(page, 'حفظ الزبون').click()
  await look('a new customer inside the invoice', field(page, 'اسم الزبون'))

  await withLines()
  await field(page, 'دفعة أولى (اختياري)').fill('1000.125')
  await look('an invoice with lines', field(page, `سعر ${product.name}`))
  await button(page, 'مراجعة الفاتورة').click()
  await look('the review of an invoice', review(page, INVOICE_REVIEW))
  await whileOffline(page, '**/api/invoices', async () => {
    await button(page, 'حفظ الفاتورة').click()
    await look('an invoice that may have been saved', problem(page, /./), { expected: OFFLINE })
  })

  await withLines()
  await field(page, `سعر ${product.name}`).fill('0')
  await field(page, `كمية ${cheap.name}`).fill('')
  await button(page, 'مراجعة الفاتورة').click()
  await look('lines with errors', page.locator('[aria-invalid]'))
  await field(page, `سعر ${product.name}`).fill('100000.125')
  await field(page, `كمية ${cheap.name}`).fill('1')
  await button(page, 'مراجعة الفاتورة').click()
  await look('a warning about the price', button(page, 'نعم، احفظ بهذا السعر'))

  await openAnew(page, `/invoices/new?customer=${stopped.id}`)
  await look('an invoice of a stopped customer', page.getByText('هذا الزبون موقوف'))
  await openAnew(page, `/invoices/new?customer=${largest.id}`)
  await choose(page, 'أضف سلعة', dearest.name, dearest.name)
  await field(page, 'تاريخ الفاتورة').fill(daysAgo(5))
  await look('the largest total', field(page, `سعر ${dearest.name}`))
  await button(page, 'مراجعة الفاتورة').click()
  await look('the review of the largest total', review(page, INVOICE_REVIEW))
  await button(page, 'حفظ الفاتورة').click()
  await look(
    'a saved invoice',
    heading(page, /فاتورة/)
      .or(page.getByText(/^حُفظت الفاتورة/))
      .last(),
  )
})

test('TC-37 the drafts and the questions about them', async ({ page, admin }) => {
  const look = await watch(page)
  const { customer, product } = shop
  const id = await addDraft(admin, shop)
  await page.goto('/invoices/drafts')
  const draft = rowOf(page, 'مسودات الفواتير', customer.fullName).first()
  await look('the drafts', draft)
  await button(draft, `حذف مسودة ${customer.fullName}`).click()
  await look('the question before a draft is deleted', question(page, 'متأكد من حذف المسودة؟'))
  await empty(page, '**/api/invoices/drafts?*')
  await page.goto('/invoices/drafts')
  await look('no drafts', page.getByText('لا توجد مسودات.'))
  await page.unroute('**/api/invoices/drafts?*')

  await page.goto(`/invoices/new?draft=${id}`)
  await look('a draft with what changed since', page.getByText('راجع ما تغيّر منذ حفظ المسودة'))
  await page.goto('/invoices/new?draft=999999999')
  await look('no such draft', page.getByRole('alert'), { expected: refused(404) })

  await openAnew(page, `/invoices/new?customer=${customer.id}`)
  await choose(page, 'أضف سلعة', product.name, product.name)
  await openSection(page, 'السلع')
  const leaving = question(page, 'لم تُحفظ الفاتورة')
  await look('the question before leaving an invoice', leaving)
  await whileOffline(page, '**/api/invoices/drafts', async () => {
    await button(leaving, 'حفظ كمسودة').click()
    await look('a draft that is not saved', leaving.getByRole('alert'), { expected: OFFLINE })
  })
  await button(leaving, 'البقاء في الصفحة').click()
  await page.reload()
  await look(
    'the question about the invoice before a reload',
    question(page, 'لديك فاتورة لم تُحفظ'),
  )
})

test('TC-37 a new payment', async ({ page, admin }) => {
  const look = await watch(page)
  const { customer, largest, newcomer } = shop
  const amount = field(page, 'المبلغ المدفوع (د.أ)')
  const goOn = button(page, 'مراجعة الدفعة')
  const customers = page.getByRole('combobox', { name: 'الزبون', exact: true })
  await page.goto('/payments/new')
  await look('a payment without a customer', customers)
  await customers.fill('عبدالرحمن')
  await look('debtors to choose from', page.getByRole('option'))

  await page.goto(`/payments/new?customer=${customer.id}`)
  await look('an empty payment', goOn)
  await goOn.click()
  await look('a payment without an amount', page.locator('[aria-invalid]'))
  await amount.fill('999999999.999')
  await look('more than the debt', problem(page, 'المبلغ أكبر من المتبقي على الزبون'))
  await page.getByRole('radio', { name: 'أختار الفواتير بنفسي' }).check()
  await goOn.click()
  await look('no invoice is chosen', problem(page, 'اختر فاتورة واحدة على الأقل'))
  await page.getByRole('radio', { name: 'تلقائي، الأقدم أولًا' }).check()
  await amount.fill('150000.250')
  await goOn.click()
  await look('the review of a payment', review(page, PAYMENT_REVIEW))
  await whileOffline(page, '**/api/payments', async () => {
    await button(page, 'حفظ الدفعة').click()
    await look('a payment that may have been saved', problem(page, /./), { expected: OFFLINE })
  })

  // The same amount again
  await admin.pay(largest, '123456.789')
  await page.goto(`/payments/new?customer=${largest.id}`)
  await amount.fill('123456.789')
  await goOn.click()
  await look('a payment that looks repeated', problem(page, 'انتبه'))
  await button(page, 'حفظ الدفعة').click()
  await look('a saved payment', page.getByText('حُفظت الدفعة، إيصال'))
  await page.goto(`/payments/new?customer=${newcomer.id}`)
  await look('a customer without a debt', page.getByText('لا يوجد دين على هذا الزبون.'))
  await page.goto('/payments/new?customer=999999999')
  await look('no such customer to pay', link(page, 'اختيار زبون آخر'), { expected: refused(404) })
})

test('TC-37 the products and their categories', async ({ page, admin }) => {
  const look = await watch(page)
  const { product, dearest } = shop
  const search = field(page, 'بحث في السلع')
  await page.goto('/products')
  await look('the products', table(page, 'السلع'))
  await search.fill(NOTHING)
  await look('no such product', page.getByText('لا توجد سلعة مطابقة.'))
  await search.fill(dearest.name)
  await look('the largest price', rowOf(page, 'السلع', dearest.name))
  await search.fill(product.name)
  await look('a product with a long name', rowOf(page, 'السلع', product.name))
  await button(page, `تعديل ${product.name}`).click()
  await look('an edit of a product', button(page, 'حفظ السلعة'))
  await page.goto('/products')
  await button(page, 'إضافة سلعة').click()
  await button(page, 'حفظ السلعة').click()
  await look('a new product with errors', page.locator('[aria-invalid]'))

  const name = `${'تصنيف طويل '.repeat(7)}${Date.now()}`
  await admin.change('/api/categories', { name, card: true })
  await page.goto('/categories')
  await look('the categories', table(page, 'التصنيفات'))
  await button(page, 'إضافة تصنيف').click()
  await look('a category without a name', page.locator('[aria-invalid]'))
  await button(page, `تعديل الاسم: ${name}`).click()
  await look('an edit of a category', button(page, 'حفظ الاسم'))
  await button(page, `حذف ${name}`).click()
  const deleting = question(page, `متأكد من حذف التصنيف ${name}؟`)
  await look('the question before a category is deleted', deleting)
  await button(deleting, 'نعم، احذفه').click()
  await look('a deleted category', page.getByText(`حُذف التصنيف ${name}`))
})

test('TC-37 the reports', async ({ page }) => {
  const look = await watch(page)
  const { customer, largest, newcomer } = shop
  const totals = page.getByLabel('المجاميع', { exact: true })
  const longAgo = 'period=BETWEEN&from=1901-01-01&to=1901-01-02'
  for (const [type, nothing] of [
    ['customers', longAgo],
    ['invoices', longAgo],
    ['collection', longAgo],
    ['ageing', `customerId=${newcomer.id}`],
  ]) {
    await page.goto(`/reports?report=${type}`)
    await look(`the report ${type}`, page.getByRole('table'))
    await page.goto(`/reports?report=${type}&${nothing}`)
    await look(`the report ${type} without lines`, page.getByText('لا توجد نتائج بهذه الفلاتر.'))
  }
  for (const { id } of [customer, largest]) {
    await page.goto(`/reports?report=customer-details&customerId=${id}`)
    await look(`the details of customer ${id}`, totals)
  }
  await page.goto('/reports?report=customer-details')
  await look('the details of nobody', page.getByText('اختر زبونًا من الفلاتر'))
  await page.goto(`/reports?report=customer-details&customerId=${newcomer.id}`)
  await look('the details of a new customer', page.getByText('لا توجد فواتير لهذا الزبون'))
  await page.goto(`/reports?report=invoices&period=BETWEEN&from=${daysAgo(1)}&to=${daysAgo(5)}`)
  await look('a report with a wrong period', page.locator('[aria-invalid]'))

  await page.goto(`/reports?report=customer-details&customerId=${customer.id}`)
  await button(page, 'تنزيل PDF للطباعة').click()
  await look('a printed report', page.getByText('نُزّل الملف.'))
  await whileOffline(page, '**/api/reports/*.pdf*', async () => {
    await button(page, 'تنزيل PDF للطباعة').click()
    await look('a report that is not printed', problem(page, /./), { expected: OFFLINE })
  })
  await whileOffline(page, '**/api/reports/**', async () => {
    await page.goto('/reports')
    await look('a report that does not arrive', button(page, 'إعادة المحاولة'), {
      expected: OFFLINE,
    })
  })
})

test('TC-37 the log, the users, the settings and the password', async ({
  page,
  admin,
  addUser,
}) => {
  const look = await watch(page)
  await page.goto('/audit-log')
  await look('the log', table(page, 'سجل العمليات'))
  await field(page, 'بحث في السجل').fill(shop.customer.fullName)
  await look('the log of a long name', rowOf(page, 'سجل العمليات', shop.customer.fullName))
  await field(page, 'بحث في السجل').fill(NOTHING)
  await look('nothing in the log', page.getByText('لا توجد عملية مطابقة.'))

  const user = await addUser({ role: 'CUSTOM', permissions: ['CUSTOMERS:view'] })
  await page.goto('/users')
  await look('the users', rowOf(page, 'المستخدمون', user.fullName))
  await button(page, 'إضافة مستخدم').click()
  await page.getByRole('radio', { name: 'صلاحيات مخصصة' }).check()
  await button(page, 'حفظ المستخدم').click()
  await look('a new user with errors', page.locator('[aria-invalid]'))
  await button(page, `إيقاف ${user.fullName}`).click()
  await look('the question before a user is stopped', question(page, /متأكد من إيقاف حساب/))

  await page.goto('/settings')
  await look('the settings', button(page, 'حفظ الإعدادات'))
  await field(page, 'اسم المحل').fill('')
  await field(page, 'عدد النسخ المحفوظة').fill('0')
  await button(page, 'حفظ إعدادات النسخ').click()
  await button(page, 'حفظ الإعدادات').click()
  await look('settings with errors', page.locator('[aria-invalid]'))
  // Copies that failed need days, or a full disk
  await page.route('**/api/backups', (route) => route.fulfill({ json: copies }))
  await page.goto('/settings')
  await look('copies of every kind', table(page, 'النسخ الاحتياطية'))

  // Google is never asked here: every state of its card comes from the test
  for (const [name, state] of driveStates) {
    await page.route('**/api/google-drive', (route) =>
      route.fulfill({ json: { ...noDrive, ...state } }),
    )
    await page.goto('/settings')
    await look(`Google Drive: ${name}`, page.getByRole('region', { name: 'Google Drive' }))
    await page.unroute('**/api/google-drive')
  }

  await page.goto('/settings')
  await look('the names of the brands', field(page, LONG_BRAND))
  const saveNames = button(page, 'حفظ أسماء الشركات')
  await field(page, LONG_BRAND).fill('م'.repeat(51))
  await saveNames.click()
  await look('a name of a brand that is too long', page.locator('[aria-invalid]'))
  await nameBrand(admin, LONG_BRAND, 'ماركة')
  await field(page, LONG_BRAND).fill('ماركة أخرى')
  await saveNames.click()
  await look('names that someone else changed', button(page, 'عرض الأسماء الحالية'), {
    expected: refused(409),
  })
  await button(page, 'عرض الأسماء الحالية').click()
  await field(page, LONG_BRAND).fill('ماركة أخرى')
  await saveNames.click()
  await look('saved names of the brands', page.getByText('حُفظت أسماء الشركات'))
  await whileOffline(page, '**/api/brand-names', async () => {
    await page.goto('/settings')
    await look('names of the brands that do not arrive', button(page, 'إعادة المحاولة'), {
      expected: OFFLINE,
    })
  })
  await page.route('**/api/brand-names', (route) => route.fulfill({ json: [] }))
  await page.goto('/settings')
  await look('no brand yet', page.getByText('لا توجد شركات بعد.'))

  await page.goto('/password')
  await look('the password', button(page, 'حفظ كلمة السر'))
})

const noDrive = {
  state: 'NONE',
  account: null,
  connectedAt: null,
  uploadedAt: null,
  uploadedBackupAt: null,
  uploading: false,
  problem: null,
  failure: null,
  code: null,
  password: null,
}
const drive = {
  state: 'CONNECTED',
  account: 'a.very.long.name.of.the.shop.and.its.owner@example.com',
  connectedAt: '2026-12-20T20:00:00Z',
  uploadedAt: '2026-12-26T20:01:00Z',
}
const driveStates: [string, object][] = [
  [
    'the code',
    {
      state: 'CODE',
      code: {
        userCode: 'GQVQ-JKEC',
        address: 'https://www.google.com/device',
        expiresAt: '2026-12-26T21:00:00Z',
      },
    },
  ],
  ['the password', { state: 'PASSWORD', password: 'k7mw-p3xd-9hta-re4n-x2fb' }],
  ['the password was already shown', { state: 'PASSWORD' }],
  ['connected', drive],
  ['no internet', { ...drive, failure: LONG_REASON }],
  ['ended', { ...drive, problem: 'DRIVE_ENDED' }],
  ['full', { ...drive, problem: 'DRIVE_FULL' }],
]

const copies = {
  status: { lastSuccessAt: '2026-12-25T20:00:00Z', problem: 'LAST_FAILED', reason: LONG_REASON },
  backups: ['RUNNING', 'DONE', 'FAILED', 'DAMAGED'].map((status, id) => ({
    id,
    createdAt: '2026-12-26T20:00:00Z',
    kind: id % 2 ? 'AUTO' : 'MANUAL',
    status,
    sizeBytes: null,
    error: status === 'FAILED' ? LONG_REASON : null,
  })),
}
