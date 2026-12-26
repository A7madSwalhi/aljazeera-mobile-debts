import type { Page } from '@playwright/test'
import { saleOf } from './support/api.ts'
import {
  button,
  choose,
  field,
  INVOICE_REVIEW,
  money,
  PAYMENT_REVIEW,
  review,
  rows,
} from './support/screens.ts'
import { expect, test } from './support/test.ts'

/** The server saves, and its answer does not arrive. */
const loseTheNextAnswer = (page: Page, path: string) =>
  page.route(
    `**${path}`,
    async (route) => {
      await route.fetch()
      await route.abort()
    },
    { times: 1 },
  )

/** Two presses before the page can change anything. */
const pressTwice = (page: Page, step: string, name: string) =>
  button(review(page, step), name).evaluate((element: HTMLButtonElement) => {
    element.click()
    element.click()
  })

test('TC-14 an invoice that is saved twice, or again after a lost answer, is one invoice', async ({
  page,
  admin,
}) => {
  const customer = await admin.addCustomer()
  const product = await admin.addProduct('هاتف', '100.000')
  const fillInvoice = async () => {
    await page.goto(`/invoices/new?customer=${customer.id}`)
    await choose(page, 'أضف سلعة', product.name, product.name)
    await button(page, 'مراجعة الفاتورة').click()
  }

  await fillInvoice()
  await pressTwice(page, INVOICE_REVIEW, 'حفظ الفاتورة')
  const saved = page.getByRole('heading', { name: /^حُفظت الفاتورة \d+$/ })
  await expect(saved).toBeVisible()
  expect(await admin.balanceOf(customer)).toBe('100.000')

  await fillInvoice()
  await loseTheNextAnswer(page, '/api/invoices')
  const save = button(review(page, INVOICE_REVIEW), 'حفظ الفاتورة')
  await save.click()
  await expect(page.getByText('قد تكون الفاتورة حُفظت قبل الخطأ')).toBeVisible()
  expect(await admin.balanceOf(customer)).toBe('200.000')
  await save.click()
  await expect(saved).toBeVisible()

  // The same request from outside the page
  const request = saleOf(customer, product)
  const [first, again] = [
    await admin.send('/api/invoices', request),
    await admin.send('/api/invoices', request),
  ]
  expect([first.status(), again.status()]).toEqual([201, 200])
  expect(await again.json()).toEqual(await first.json())

  await page.goto(`/customers/${customer.id}`)
  await expect(rows(page, 'كل الفواتير')).toHaveCount(3)
  expect(await admin.balanceOf(customer)).toBe('300.000')
})

test('TC-08 a payment that is saved twice, or again after a lost answer, is one receipt', async ({
  page,
  admin,
}) => {
  const customer = await admin.addCustomer()
  await admin.sell(customer, await admin.addProduct('هاتف', '150.000'))
  const fillPayment = async (amount: string) => {
    await page.goto(`/payments/new?customer=${customer.id}`)
    await field(page, 'المبلغ المدفوع (د.أ)').fill(amount)
    await button(page, 'مراجعة الدفعة').click()
  }

  await fillPayment('50')
  await pressTwice(page, PAYMENT_REVIEW, 'حفظ الدفعة')
  await expect(page.getByText(`والمتبقي عليه ${money('100.000')}`)).toBeVisible()

  await fillPayment('30')
  await loseTheNextAnswer(page, '/api/payments')
  const save = button(review(page, PAYMENT_REVIEW), 'حفظ الدفعة')
  await save.click()
  await expect(page.getByText('قد تكون الدفعة حُفظت قبل الخطأ')).toBeVisible()
  expect(await admin.balanceOf(customer)).toBe('70.000')
  await save.click()
  await expect(page.getByText(`والمتبقي عليه ${money('70.000')}`)).toBeVisible()

  // The same request from outside the page
  const request = await admin.reviewedPayment(customer, '20.000')
  const [first, again] = [
    await admin.send('/api/payments', request),
    await admin.send('/api/payments', request),
  ]
  expect([first.status(), again.status()]).toEqual([201, 200])
  // The moment is the same, but the first answer has it with more decimals than what is saved (#119)
  expect(await again.json()).toEqual({ ...(await first.json()), createdAt: expect.any(String) })

  await page.goto(`/customers/${customer.id}`)
  await expect(rows(page, 'كل الدفعات')).toHaveCount(3)
  expect(await admin.balanceOf(customer)).toBe('50.000')
})
