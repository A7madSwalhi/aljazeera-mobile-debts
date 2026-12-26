import { test as base, type Browser, type Page } from '@playwright/test'
import { Api, PASSWORD, TEMPORARY_PASSWORD, type Role } from './api.ts'

/** The session of the ADMIN, which first-setup.ts opens. */
export const ADMIN_SESSION = './reports/e2e/admin-session.json'

type Fixtures = {
  /** The server as the ADMIN sees it, for what a test starts from and for what it finds at the end. */
  admin: Api
  /** A new user with a temporary password. Stopped after the test. */
  addUser: (role: Role) => Promise<{ username: string; fullName: string }>
  /** A page of a new user, who has changed the temporary password already. */
  signInAs: (role: Role) => Promise<{ page: Page; api: Api }>
}

/** Every page is of the ADMIN, except those of signInAs. */
export const test = base.extend<Fixtures>({
  storageState: ADMIN_SESSION,

  admin: async ({ request }, provide) => provide(new Api(request)),

  addUser: async ({ admin }, provide) => {
    const added: string[] = []
    await provide(async (role) => {
      const user = await admin.addUser(role)
      added.push(user.username)
      return user
    })
    await admin.stopUsers((username) => added.includes(username))
  },

  signInAs: async ({ browser, addUser }, provide) => {
    const pages: Page[] = []
    await provide(async (role) => {
      const { username } = await addUser(role)
      const page = await pageWithoutSession(browser)
      pages.push(page)
      const api = new Api(page.context().request)
      await api.signIn(username, TEMPORARY_PASSWORD)
      const passwords = { currentPassword: TEMPORARY_PASSWORD, newPassword: PASSWORD }
      const answer = await api.send('/api/auth/password', passwords)
      if (!answer.ok()) throw new Error(await answer.text())
      return { page, api }
    })
    for (const page of pages) await page.context().close()
  },
})

/** Another device. It has the address and the screen of the project. */
export const pageWithoutSession = async (browser: Browser) =>
  (await browser.newContext({ storageState: { cookies: [], origins: [] } })).newPage()

export { expect } from '@playwright/test'
