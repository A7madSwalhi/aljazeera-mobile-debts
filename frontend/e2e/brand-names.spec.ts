import { randomInt } from 'node:crypto'
import { button, choose, field, openSection, rowOf } from './support/screens.ts'
import { expect, test } from './support/test.ts'

test('TC-54 a new brand appears by itself, and its saved Arabic name finds the product', async ({
  page,
  admin,
}) => {
  const number = () => randomInt(100_000_000, 1_000_000_000)
  const brand = `Marka${number()}`
  // Another number, so that only the saved name can find the product
  const name = `ماركة${number()}`
  const product = await admin.addProduct('هاتف', '100.000', brand)
  const customer = await admin.addCustomer()
  await page.goto('/products')
  await field(page, 'بحث في السلع').fill(name)
  await expect(page.getByText('لا توجد سلعة مطابقة.')).toBeVisible()

  await openSection(page, 'الإعدادات')
  await expect(field(page, brand)).toHaveValue('')
  await field(page, brand).fill(name)
  await button(page, 'حفظ أسماء الشركات').click()
  await expect(page.getByText('حُفظت أسماء الشركات')).toBeVisible()
  await page.reload()
  await expect(field(page, brand)).toHaveValue(name)

  await openSection(page, 'السلع')
  await field(page, 'بحث في السلع').fill(name)
  await expect(rowOf(page, 'السلع', product.name)).toBeVisible()

  await page.goto(`/invoices/new?customer=${customer.id}`)
  await choose(page, 'أضف سلعة', name, product.name)
  await expect(field(page, `كمية ${product.name}`)).toHaveValue('1')
})
