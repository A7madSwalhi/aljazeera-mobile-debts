import { readFile } from 'node:fs/promises'
import { expect, type Page } from '@playwright/test'
import type { Customer } from './api.ts'
import { sum } from './money.ts'
import { amountsIn } from './pdf.ts'
import { button, cell, fact, field, invoiceRow, link, money, rowOf, rows } from './screens.ts'

/** The two sums of the whole shop on the home page. */
export type ShopTotals = { debt: string; collectedToday: string }

export async function readShopTotals(page: Page): Promise<ShopTotals> {
  await page.goto('/')
  const debt = page.getByRole('region', { name: 'ملخص الديون' }).getByText('د.أ').locator('..')
  await expect(debt).toBeVisible()
  return {
    debt: ((await debt.textContent()) ?? '').replace(' د.أ', ''),
    collectedToday: (await fact(page, 'تحصيل اليوم').textContent()) ?? '',
  }
}

export type Account = {
  customer: Customer
  /** What the customer owes, bought and paid. All of it today. */
  remaining: string
  invoiced: string
  paid: string
  /** Without the voided ones. */
  invoiceCount: number
  /** The one that stays to the end. All the payments go to it. */
  invoice: { id: number; no: number; total: string; remaining: string; status: string }
}

/** Every screen that shows what a customer owes says the same, and so do the reports and the PDF. */
export async function expectEverywhere(page: Page, before: ShopTotals, account: Account) {
  const { customer, remaining, invoiced, paid, invoiceCount, invoice } = account
  const { fullName, phone, id } = customer
  const owes = remaining !== '0.000'
  const debt = sum(before.debt, remaining)

  // The debtors: the sums of the shop, and the line of the customer
  expect(await readShopTotals(page)).toEqual({
    debt,
    collectedToday: sum(before.collectedToday, paid),
  })
  await field(page, 'بحث في المدينين').fill(phone)
  if (owes) {
    await expect(rows(page, 'المدينون')).toHaveCount(1)
    await expect(cell(rowOf(page, 'المدينون', fullName), 'المتبقي (د.أ)')).toHaveText(remaining)
  } else {
    await expect(page.getByText('لا يوجد زبون مطابق. جرّب اسمًا أو رقمًا آخر.')).toBeVisible()
  }

  // The customers
  await page.goto('/customers')
  await field(page, 'بحث في الزبائن').fill(phone)
  const line = rowOf(page, 'الزبائن', fullName)
  await expect(cell(line, 'المتبقي (د.أ)')).toHaveText(remaining)
  await expect(cell(line, 'عدد الفواتير')).toHaveText(String(invoiceCount))

  // The account, with the balance after the last line of its statement
  await page.goto(`/customers/${id}`)
  await expect(fact(page, 'المتبقي عليه')).toHaveText(money(remaining))
  await expect(fact(page, 'مجموع فواتيره')).toHaveText(money(invoiced))
  await expect(fact(page, 'المدفوع')).toHaveText(money(paid))
  const invoiceLine = invoiceRow(page, 'كل الفواتير', invoice.no)
  await expect(cell(invoiceLine, 'المتبقي (د.أ)')).toHaveText(invoice.remaining)
  await expect(cell(invoiceLine, 'الحالة')).toHaveText(invoice.status)
  await expect(cell(rows(page, 'كشف الحساب').last(), 'الرصيد بعدها (د.أ)')).toHaveText(remaining)

  // All the invoices, and from there the invoice
  await page.goto('/invoices')
  await field(page, 'بحث').fill(String(invoice.no))
  const listed = invoiceRow(page, 'الفواتير', invoice.no)
  await expect(cell(listed, 'المجموع (د.أ)')).toHaveText(invoice.total)
  await expect(cell(listed, 'المدفوع (د.أ)')).toHaveText(paid)
  await expect(cell(listed, 'المتبقي (د.أ)')).toHaveText(invoice.remaining)
  await expect(cell(listed, 'الحالة')).toHaveText(invoice.status)
  await link(listed, String(invoice.no)).click()
  await expect(page).toHaveURL(`/invoices/${invoice.id}`)
  await expect(fact(page, 'المتبقي')).toHaveText(money(invoice.remaining))
  await expect(page.getByText(invoice.status, { exact: true })).toBeVisible()

  // The page that takes a payment
  await page.goto(`/payments/new?customer=${id}`)
  await expect(
    page.getByText(
      owes ? `${fullName}، المتبقي ${money(remaining)}` : 'لا يوجد دين على هذا الزبون.',
    ),
  ).toBeVisible()

  await expectInReports(page, account, debt)
}

async function expectInReports(page: Page, account: Account, debt: string) {
  const { customer, remaining, invoiced, paid } = account
  const { fullName, id } = customer
  const total = (label: string) => fact(page, label)

  // TC-33: without filters the report has the debt of the home page
  await page.goto('/reports?report=customers')
  await expect(total('المتبقي')).toHaveText(debt)
  const line = rowOf(page, 'تقرير الزبائن', fullName)
  const next = button(page, 'التالي')
  await expect(rows(page, 'تقرير الزبائن').first()).toBeVisible()
  // Nothing filters this report by a customer, so turn its pages
  while (!(await line.isVisible()) && (await next.isVisible()) && (await next.isEnabled())) {
    const status = page.getByText(/^من \d+ إلى \d+، المجموع \d+$/)
    const shown = (await status.textContent()) ?? ''
    await next.click()
    await expect(status).not.toHaveText(shown)
  }
  await expect(cell(line, 'المتبقي (د.أ)')).toHaveText(remaining)
  await expect(cell(line, 'المجموع (د.أ)')).toHaveText(invoiced)
  await expect(cell(line, 'المدفوع (د.أ)')).toHaveText(paid)

  await page.goto(`/reports?report=invoices&customerId=${id}`)
  await expect(total('المتبقي')).toHaveText(remaining)
  await expect(total('المجموع')).toHaveText(invoiced)
  await expect(total('المدفوع')).toHaveText(paid)

  await page.goto(`/reports?report=collection&customerId=${id}`)
  await expect(total('مجموع التحصيل')).toHaveText(paid)

  await page.goto(`/reports?report=ageing&customerId=${id}`)
  await expect(total('مجموع الديون')).toHaveText(remaining)

  await page.goto(`/reports?report=customer-details&customerId=${id}`)
  await expect(total('المتبقي')).toHaveText(remaining)
  await expect(total('المجموع')).toHaveText(invoiced)
  await expect(total('المدفوع')).toHaveText(paid)

  // The same report on paper starts with the same three sums
  const downloading = page.waitForEvent('download')
  await button(page, 'تنزيل PDF للطباعة').click()
  const file = await downloading
  expect(file.suggestedFilename()).toMatch(/\.pdf$/)
  const amounts = amountsIn(await readFile(await file.path()))
  expect(amounts.slice(0, 3)).toEqual([invoiced, paid, remaining])
}
