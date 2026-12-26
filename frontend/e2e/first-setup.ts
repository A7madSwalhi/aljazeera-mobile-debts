import { expect, test } from '@playwright/test'
import { ADMIN, Api, PASSWORD } from './support/api.ts'
import { button, field, link, sidewaysScroll } from './support/screens.ts'
import { ADMIN_SESSION } from './support/test.ts'

/**
 * On an empty database this is how a shop starts. On one that the tests used before the account is
 * there already. On any other database it stops here, before anything is added.
 */
test('TC-01 TC-29 TC-37 the first ADMIN is created once, and after it only the login opens', async ({
  page,
}) => {
  await page.goto('/customers')
  const setup = page.getByRole('heading', { name: 'إعداد النظام لأول مرة' })
  const login = page.getByRole('heading', { name: 'تسجيل الدخول' })
  await expect(setup.or(login)).toBeVisible()

  if (await setup.isVisible()) {
    expect(await sidewaysScroll(page)).toBe(0)
    await field(page, 'الاسم').fill(ADMIN.fullName)
    await field(page, 'اسم المستخدم بالإنجليزية').fill(ADMIN.username)
    await field(page, 'كلمة السر').fill(PASSWORD)
    await field(page, 'تأكيد كلمة السر').fill(PASSWORD)
    await button(page, 'إنشاء الحساب').click()
    await expect(page.getByText('تم إنشاء الحساب بصلاحية كاملة')).toBeVisible()
    await link(page, 'تسجيل الدخول').click()
    await expect(login).toBeVisible()
  }

  // TC-29: the page, and the request behind it
  await page.goto('/setup')
  await expect(page).toHaveURL('/login')
  const second = { fullName: 'شخص آخر', username: 'another', password: PASSWORD }
  const refusal = await new Api(page.request).send('/api/setup', second)
  expect(refusal.status()).toBe(409)
  expect(await refusal.json()).toMatchObject({ code: 'SETUP_DONE' })

  // TC-01: without a session a page leads to the login, and after it to the same page
  await page.goto('/customers')
  await expect(page).toHaveURL('/login?from=%2Fcustomers')
  expect(await sidewaysScroll(page)).toBe(0)
  await field(page, 'اسم المستخدم').fill(ADMIN.username)
  await field(page, 'كلمة السر').fill(PASSWORD)
  await button(page, 'دخول').click()
  await expect(
    page.getByRole('heading', { name: 'الزبائن', level: 1 }),
    'this database is not one of these tests: use an empty one',
  ).toBeVisible()

  await page.context().storageState({ path: ADMIN_SESSION })
  // Of a run that was stopped in the middle
  await new Api(page.request).stopUsers(
    (username) => username.startsWith('e2e-') && username !== ADMIN.username,
  )
})
