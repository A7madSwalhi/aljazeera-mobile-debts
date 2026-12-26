import type { Page } from '@playwright/test'
import {
  button,
  choose,
  field,
  INVOICE_REVIEW,
  openSection,
  review,
  rowOf,
  rows,
} from './support/screens.ts'
import { expect, pageWithoutSession, test } from './support/test.ts'
import { ADMIN, PASSWORD } from './support/api.ts'

const DRAFTS = 'مسودات الفواتير'
const question = (page: Page, name: string) => page.getByRole('dialog', { name })
const LEAVING = 'لم تُحفظ الفاتورة'
const RETURNED = 'لديك فاتورة لم تُحفظ'

test('TC-48 an unfinished invoice is saved as a draft, which is no debt until its invoice is saved', async ({
  page,
  admin,
}) => {
  const customer = await admin.addCustomer()
  const product = await admin.addProduct('هاتف', '100.000')
  await page.goto(`/invoices/new?customer=${customer.id}`)
  await choose(page, 'أضف سلعة', product.name, product.name)

  await openSection(page, 'السلع')
  await button(question(page, LEAVING), 'البقاء في الصفحة').click()
  await expect(field(page, `كمية ${product.name}`)).toHaveValue('1')
  await openSection(page, 'السلع')
  await button(question(page, LEAVING), 'حفظ كمسودة').click()
  await expect(page.getByRole('heading', { name: 'السلع', level: 1 })).toBeVisible()
  expect(await admin.balanceOf(customer)).toBe('0.000')

  // The price changes before the draft is opened again
  await admin.setPrice(product, '110.000')
  await page.goto('/invoices/drafts')
  const draft = rowOf(page, DRAFTS, customer.fullName)
  await expect(draft).toContainText('100.000')
  await draft.getByRole('link', { name: `إكمال مسودة ${customer.fullName}` }).click()
  await expect(page.getByText('راجع ما تغيّر منذ حفظ المسودة')).toBeVisible()
  await field(page, `سعر ${product.name}`).fill('110')
  await button(page, 'مراجعة الفاتورة').click()
  await button(review(page, INVOICE_REVIEW), 'حفظ الفاتورة').click()
  await expect(page.getByRole('heading', { name: /^حُفظت الفاتورة \d+$/ })).toBeVisible()
  expect(await admin.balanceOf(customer)).toBe('110.000')

  await page.goto('/invoices/drafts')
  await expect(page.getByRole('heading', { name: DRAFTS, level: 1 })).toBeVisible()
  await expect(page.getByText('جارٍ التحميل')).toHaveCount(0)
  await expect(draft).toHaveCount(0)
})

test('TC-49 a reload or an ended session asks the same user, and nobody else', async ({
  browser,
  admin,
  signInAs,
}) => {
  const product = await admin.addProduct('هاتف', '100.000')
  const { page, api } = await signInAs({
    role: 'CUSTOM',
    permissions: ['INVOICES:view', 'INVOICES:create'],
  })
  const write = async () => {
    await page.goto('/invoices/new')
    await choose(page, 'أضف سلعة', product.name, product.name)
  }
  await write()
  await page.reload()
  await button(question(page, RETURNED), 'حفظ كمسودة').click()
  await expect(page).toHaveURL(/\/invoices\/new\?draft=\d+$/)
  const id = page.url().match(/\d+$/)?.[0]
  await expect(field(page, `كمية ${product.name}`)).toHaveValue('1')

  // Another user without the right to see it, and the ADMIN who may
  const other = await signInAs({
    role: 'CUSTOM',
    permissions: ['INVOICES:view', 'INVOICES:create'],
  })
  expect((await other.page.request.get(`/api/invoices/drafts/${id}`)).status()).toBe(404)
  await admin.get(`/api/invoices/drafts/${id}`)

  // The session ends in the middle of the next one, and someone else signs in on this device
  await write()
  await api.send('/api/auth/logout', {})
  await openSection(page, 'الفواتير')
  await button(question(page, LEAVING), 'حفظ كمسودة').click()
  await expect(page.getByRole('heading', { name: 'تسجيل الدخول' })).toBeVisible()
  await field(page, 'اسم المستخدم').fill(ADMIN.username)
  await field(page, 'كلمة السر').fill(PASSWORD)
  await button(page, 'دخول').click()
  await expect(page.getByRole('heading', { name: 'فاتورة جديدة', level: 1 })).toBeVisible()
  await expect(question(page, RETURNED)).toHaveCount(0)
  expect(await page.evaluate(() => sessionStorage.getItem('unsaved-invoices'))).toBeNull()

  // Nothing of it reaches another device either
  const elsewhere = await pageWithoutSession(browser)
  await elsewhere.goto('/')
  expect(await elsewhere.evaluate(() => sessionStorage.length)).toBe(0)
  await elsewhere.context().close()
})

test('TC-50 two tabs with the same draft give one invoice, and a deleted draft is gone', async ({
  page,
  admin,
}) => {
  const customer = await admin.addCustomer()
  const product = await admin.addProduct('هاتف', '100.000')
  const save = async () => {
    const answer = await admin.send('/api/invoices/drafts', {
      requestKey: crypto.randomUUID(),
      version: null,
      customerId: customer.id,
      items: [{ productId: product.id, quantity: '1', unitPrice: '100', listPrice: '100' }],
    })
    expect(answer.status()).toBe(201)
    return ((await answer.json()) as { id: number }).id
  }
  const id = await save()
  const second = await page.context().newPage()
  for (const tab of [page, second]) {
    await tab.goto(`/invoices/new?draft=${id}`)
    await button(tab, 'مراجعة الفاتورة').click()
  }
  for (const tab of [page, second]) {
    await button(review(tab, INVOICE_REVIEW), 'حفظ الفاتورة').click()
    await expect(tab.getByRole('heading', { name: /^حُفظت الفاتورة \d+$/ })).toBeVisible()
  }
  expect(await admin.balanceOf(customer)).toBe('100.000')
  await second.close()

  await save()
  await page.goto('/invoices/drafts')
  const draft = rowOf(page, DRAFTS, customer.fullName)
  await button(draft, `حذف مسودة ${customer.fullName}`).click()
  await expect(rows(page, DRAFTS).first()).toBeAttached()
  await button(question(page, 'متأكد من حذف المسودة؟'), 'نعم، احذفها').click()
  await expect(page.getByText(`حُذفت المسودة: ${customer.fullName}`)).toBeVisible()
  await expect(draft).toHaveCount(0)
  expect(await admin.balanceOf(customer)).toBe('100.000')
})
