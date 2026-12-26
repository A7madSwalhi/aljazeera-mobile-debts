import type { APIResponse, Page } from '@playwright/test'
import { daysAgo, PASSWORD, paymentOf, saleOf, TEMPORARY_PASSWORD } from './support/api.ts'
import {
  button,
  field,
  link,
  money,
  openSection,
  PAYMENT_REVIEW,
  review,
  rowOf,
} from './support/screens.ts'
import { expect, pageWithoutSession, test } from './support/test.ts'

async function expectDenied(answer: APIResponse) {
  expect(answer.status()).toBe(403)
  expect(await answer.json()).toMatchObject({ code: 'ACCESS_DENIED' })
}

const sectionLink = (page: Page, title: string) =>
  page
    .getByRole('navigation', { name: 'الأقسام', includeHidden: true })
    .getByRole('link', { name: title, exact: true, includeHidden: true })

test('TC-18 a VIEWER sees the debt, and can change nothing, not even without the page', async ({
  admin,
  signInAs,
}) => {
  const customer = await admin.addCustomer()
  const product = await admin.addProduct('هاتف', '150.000')
  const invoice = await admin.sell(customer, product)
  const receipt = await admin.pay(customer, '20.000')
  const { page, api } = await signInAs({ role: 'VIEWER' })

  await page.goto('/')
  await field(page, 'بحث في المدينين').fill(customer.phone)
  await link(page, customer.fullName).click()
  await expect(page.getByRole('heading', { name: customer.fullName, level: 1 })).toBeVisible()
  await expect(rowOf(page, 'كل الدفعات', `R-${receipt.receiptNo}`)).toBeVisible()
  for (const name of ['تسجيل دفعة', 'فاتورة جديدة']) await expect(link(page, name)).toHaveCount(0)
  await expect(page.getByRole('button', { name: /تصحيح|إلغاء|إضافة/ })).toHaveCount(0)
  await expect(sectionLink(page, 'السلع')).toHaveCount(1)
  for (const title of ['فاتورة جديدة', 'المستخدمون', 'الإعدادات'])
    await expect(sectionLink(page, title)).toHaveCount(0)
  await page.goto(`/payments/new?customer=${customer.id}`)
  await expect(page.getByRole('heading', { name: 'لا تملك صلاحية' })).toBeVisible()

  await expectDenied(await api.send('/api/payments', paymentOf(customer, '10.000')))
  await expectDenied(await api.send('/api/invoices', saleOf(customer, product)))
  await expectDenied(await api.send(`/api/invoices/${invoice.id}/void`, { reason: 'خطأ' }))
  expect(await admin.balanceOf(customer)).toBe('130.000')
})

test('TC-21 TC-25 a cashier takes a payment, but does not void one or sell on a past day', async ({
  admin,
  signInAs,
}) => {
  const customer = await admin.addCustomer()
  const product = await admin.addProduct('هاتف', '150.000')
  await admin.sell(customer, product)
  const permissions = ['CUSTOMERS', 'INVOICES', 'PAYMENTS'].flatMap((section) =>
    section === 'CUSTOMERS' ? [`${section}:view`] : [`${section}:view`, `${section}:create`],
  )
  const { page, api } = await signInAs({ role: 'CUSTOM', permissions })

  await page.goto(`/customers/${customer.id}`)
  await link(page, 'تسجيل دفعة').click()
  await field(page, 'المبلغ المدفوع (د.أ)').fill('50')
  await button(page, 'مراجعة الدفعة').click()
  await button(review(page, PAYMENT_REVIEW), 'حفظ الدفعة').click()
  await expect(page.getByText(`والمتبقي عليه ${money('100.000')}`)).toBeVisible()

  await page.goto(`/customers/${customer.id}`)
  await expect(rowOf(page, 'كل الدفعات', '50.000')).toBeVisible()
  await expect(page.getByRole('button', { name: /تصحيح|إلغاء/ })).toHaveCount(0)
  type Account = { payments: { items: { id: number }[] } }
  const [payment] = (await api.get<Account>(`/api/customers/${customer.id}`)).payments.items
  await expectDenied(await api.send(`/api/payments/${payment.id}/void`, { reason: 'خطأ' }))

  await page.goto(`/invoices/new?customer=${customer.id}`)
  await expect(page.getByText('تاريخ الفاتورة')).toBeVisible()
  await expect(field(page, 'تاريخ الفاتورة')).toHaveCount(0)
  await expectDenied(await api.send('/api/invoices', saleOf(customer, product, daysAgo(1))))
  expect(await admin.balanceOf(customer)).toBe('100.000')
})

test('TC-38 TC-39 a user without the customers starts from the products, and opens no report', async ({
  signInAs,
}) => {
  const { page, api } = await signInAs({
    role: 'CUSTOM',
    permissions: ['PRODUCTS:view', 'AUDIT_LOGS:view'],
  })
  await page.goto('/')
  await expect(page).toHaveURL('/products')
  await expect(page.getByRole('heading', { name: 'السلع', level: 1 })).toBeVisible()
  await openSection(page, 'سجل العمليات')
  await expect(page.getByRole('heading', { name: 'سجل العمليات', level: 1 })).toBeVisible()

  await page.goto('/customers')
  await expect(page.getByRole('heading', { name: 'لا تملك صلاحية' })).toBeVisible()
  await expect(page).toHaveURL('/customers')
  await expectDenied(await api.request.get('/api/customers'))

  await expectDenied(await api.request.get('/api/reports/customers.pdf'))
  await expectDenied(await api.request.get('/api/reports/customers'))
})

test('a temporary password opens nothing before it is changed', async ({ addUser, browser }) => {
  const { username, fullName } = await addUser({ role: 'VIEWER' })
  const page = await pageWithoutSession(browser)
  await page.goto('/customers')
  await field(page, 'اسم المستخدم').fill(username)
  await field(page, 'كلمة السر').fill(TEMPORARY_PASSWORD)
  await button(page, 'دخول').click()
  await expect(page.getByRole('heading', { name: 'تغيير كلمة السر' })).toBeVisible()
  await page.goto('/reports')
  await expect(page.getByRole('heading', { name: 'تغيير كلمة السر' })).toBeVisible()
  expect((await page.request.get('/api/customers')).status()).toBe(403)

  await field(page, 'كلمة السر الحالية').fill(TEMPORARY_PASSWORD)
  await field(page, 'كلمة السر الجديدة').fill(PASSWORD)
  await field(page, 'تأكيد كلمة السر').fill(PASSWORD)
  await button(page, 'حفظ كلمة السر').click()
  await link(page, 'متابعة إلى النظام').click()
  await expect(page.getByRole('heading', { name: 'التقارير', level: 1 })).toBeVisible()

  // And out again, after which the page is closed
  const menu = button(page, 'القائمة')
  if (await menu.isVisible()) await menu.click()
  await expect(page.getByText(`${fullName}، مشاهدة فقط`)).toBeVisible()
  await button(page, 'خروج').click()
  await expect(page.getByRole('heading', { name: 'تسجيل الدخول' })).toBeVisible()
  await page.goto('/customers')
  await expect(page).toHaveURL('/login?from=%2Fcustomers')
  await page.context().close()
})
