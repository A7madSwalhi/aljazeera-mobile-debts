import { expect, type Locator, type Page } from '@playwright/test'

/** What the tests read and press on the screens. By role and name, as a person finds them. */

const escaped = (text: string) => text.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')

/** From the menu, which a phone keeps behind a button. */
export async function openSection(page: Page, title: string) {
  const link = page
    .getByRole('navigation', { name: 'الأقسام' })
    .getByRole('link', { name: title, exact: true })
  const menu = page.getByRole('button', { name: 'القائمة', exact: true })
  await expect(link.or(menu).first()).toBeVisible()
  if (await menu.isVisible()) await menu.click()
  await link.click()
}

export const field = (scope: Page | Locator, label: string) =>
  scope.getByLabel(label, { exact: true })

export const button = (scope: Page | Locator, name: string) =>
  scope.getByRole('button', { name, exact: true })

export const link = (scope: Page | Locator, name: string) =>
  scope.getByRole('link', { name, exact: true })

/** The value under a small label, such as "المتبقي عليه". */
export const fact = (scope: Page | Locator, label: string) =>
  scope
    .locator('dt')
    .filter({ hasText: new RegExp(`^${escaped(label)}$`) })
    .locator('xpath=following-sibling::dd')

/** With its currency, as Money.tsx writes it. */
export const money = (amount: string) => `${amount} د.أ`

/** The rows of a table, without the one that has the names of the columns. */
export const rows = (page: Page, table: string) =>
  page
    .getByRole('table', { name: table, exact: true })
    .getByRole('row')
    .filter({ hasNot: page.getByRole('columnheader') })

export const rowOf = (page: Page, table: string, name: string) =>
  rows(page, table).filter({ hasText: name })

/** By its whole number: the same digits may be a part of the name of a product in another row. */
export const invoiceRow = (page: Page, table: string, invoiceNo: number) =>
  rows(page, table).filter({
    has: page.getByRole('link', { name: String(invoiceNo), exact: true }),
  })

/** One cell of a row. On a phone the name of its column is written inside it. */
export const cell = (row: Locator, column: string) => row.locator(`[data-label="${column}"]`)

/** Types into a search that offers a list, and takes the only answer. */
export async function choose(page: Page, label: string, text: string, option: string) {
  await page.getByRole('combobox', { name: label, exact: true }).fill(text)
  await page.getByRole('option').filter({ hasText: option }).click()
}

/** The step where the user reads the amounts before a financial save. */
export const review = (page: Page, title: string) =>
  page.getByRole('group', { name: title, exact: true })

export const PAYMENT_REVIEW = 'تأكد من المبلغ قبل الحفظ'
export const INVOICE_REVIEW = 'تأكد من الفاتورة قبل الحفظ'

/** The number at the end of the address of a page, such as /invoices/12. */
export const idIn = (address: string | null) => Number(address?.match(/\d+$/)?.[0])

/** @returns by how many pixels the page is wider than the screen */
export const sidewaysScroll = (page: Page) =>
  page.evaluate(() => {
    const { scrollWidth, clientWidth } = document.documentElement
    return scrollWidth - clientWidth
  })
