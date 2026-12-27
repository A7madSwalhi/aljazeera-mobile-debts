import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { DraftRequest, OpenedDraft } from '../invoice-draft.ts'
import { createRoutes } from '../routes.tsx'
import { sectionGroups } from '../sections.ts'
import {
  openLoginWithoutSession,
  openPasswordChangeWhenRequired,
  type CurrentUser,
} from '../session.ts'

/** The whole app with a server that keeps the drafts (S-44). */

const owner: CurrentUser = {
  id: 1,
  username: 'owner',
  fullName: 'صاحب المحل',
  role: 'ADMIN',
  mustChangePassword: false,
  permissions: [],
}
const seller: CurrentUser = {
  ...owner,
  id: 2,
  username: 'sara',
  fullName: 'سارة',
  role: 'CUSTOM',
  permissions: ['INVOICES:view', 'INVOICES:create'],
}
const phone = { id: 26, name: 'Samsung Galaxy A17', defaultPrice: '199.000', active: true }

const opened = (change: Partial<OpenedDraft> = {}): OpenedDraft => ({
  id: 7,
  requestKey: '0b8f7c1e-5d0a-4c55-9d5e-2f1f6b1f7a10',
  version: 3,
  createdBy: { id: 1, fullName: 'صاحب المحل' },
  createdAt: '2026-12-26T07:00:00Z',
  updatedAt: '2026-12-26T07:00:00Z',
  customer: { id: 5, fullName: 'محمد العلي', phone: '0790000101', active: true },
  invoiceDate: null,
  dueDate: '2027-01-25',
  firstPayment: { amount: '50', method: 'CLIQ' },
  items: [
    {
      productId: 26,
      name: phone.name,
      active: true,
      quantity: '2',
      unitPrice: '199.000',
      seenPrice: '199.000',
      listPrice: '199.000',
    },
  ],
  ...change,
})

const line = {
  id: 7,
  createdBy: { id: 2, fullName: 'سارة' },
  updatedAt: '2026-12-26T07:00:00Z',
  customerName: 'محمد العلي',
  itemCount: 2,
  total: '398.000',
}
const emptyLine = { ...line, id: 8, customerName: null, itemCount: 0, total: null }

type Sent = { method: string; path: string; body: unknown }

const fetchMock = vi.fn<typeof fetch>()
/** Null without a session. */
let user: CurrentUser | null
/** The next login. */
let next: CurrentUser
let draft: OpenedDraft
let lines: (typeof line | typeof emptyLine)[]
let sent: Sent[]
/** The answer to the save of a draft. */
let saveDraft: () => Response | Promise<Response>

const refusal = (status: number, code: string, detail: string, errors = {}) =>
  Response.json({ status, code, detail, errors }, { status })
const empty = () => new Response(null, { status: 204 })
const page = (items: unknown[]) => Response.json({ items, page: 0, size: 20, total: items.length })

beforeEach(() => {
  // 11:00 in Amman. Only the date: the timers of the pickers stay real
  vi.useFakeTimers({ now: new Date('2026-12-26T08:00:00Z'), toFake: ['Date'] })
  user = owner
  next = owner
  draft = opened()
  lines = [line, emptyLine]
  sent = []
  saveDraft = () => Response.json({ id: 7 }, { status: 201 })
  Element.prototype.scrollIntoView = () => {}
  vi.stubGlobal('fetch', fetchMock)
  fetchMock.mockImplementation(async (input, init) => {
    const { pathname, searchParams } = new URL(String(input), 'http://shop')
    const method = init?.method ?? 'GET'
    if (pathname === '/api/auth/csrf')
      return Response.json({ headerName: 'X-CSRF-TOKEN', token: 't' })
    if (method !== 'GET')
      sent.push({ method, path: pathname, body: JSON.parse(String(init?.body ?? 'null')) })
    if (pathname === '/api/setup') return Response.json({ required: false })
    if (pathname === '/api/auth/login') {
      user = next
      return empty()
    }
    if (!user) return refusal(401, 'UNAUTHENTICATED', 'انتهت الجلسة.')
    if (pathname === '/api/auth/me') return Response.json(user)
    if (pathname === '/api/categories') return Response.json([])
    if (pathname === '/api/auth/logout') {
      user = null
      return empty()
    }
    if (pathname === '/api/checks')
      return Response.json({
        books: { checkedAt: '2026-12-27T06:00:00Z', failed: false, differences: [] },
        clock: { now: new Date().toISOString(), lastOperationAt: null, behind: false },
      })
    if (pathname === '/api/backups/status') return Response.json({ late: false })
    if (pathname === '/api/invoices/products')
      return page(searchParams.get('barcode') === '111' ? [phone] : [])
    if (pathname === '/api/invoices/drafts') return method === 'POST' ? saveDraft() : page(lines)
    if (pathname === '/api/invoices/drafts/7') {
      if (method === 'GET') return Response.json(draft)
      lines = [emptyLine]
      return empty()
    }
    if (pathname === '/api/invoices' && method === 'POST')
      return Response.json(
        { id: 9, invoiceNo: 1043, totalAmount: '398.000', debtAmount: '348.000', receiptNo: 1007 },
        { status: 201 },
      )
    if (pathname.startsWith('/api/invoices/drafts/'))
      return refusal(404, 'DRAFT_NOT_FOUND', 'المسودة غير موجودة. ربما حُذفت أو حُفظت فاتورتها.')
    return page([])
  })
})
afterEach(() => {
  sessionStorage.clear()
  vi.useRealTimers()
  vi.unstubAllGlobals()
  fetchMock.mockReset()
})

let router: ReturnType<typeof createMemoryRouter>

/** Again after a reload: the page is new and the storage of the tab stays. */
async function open(path: string, heading = 'فاتورة جديدة') {
  cleanup()
  router = createMemoryRouter(createRoutes(sectionGroups), { initialEntries: [path] })
  openLoginWithoutSession(router)
  openPasswordChangeWhenRequired(router)
  render(<RouterProvider router={router} />)
  await screen.findByRole('heading', { level: 1, name: heading })
}

const address = () => router.state.location.pathname + router.state.location.search
const click = (name: string | RegExp) => userEvent.click(screen.getByRole('button', { name }))
const follow = (name: string) =>
  userEvent.click(within(screen.getByRole('navigation')).getByRole('link', { name }))
const field = (label: string | RegExp) => screen.getByLabelText<HTMLInputElement>(label)
const dialog = (name: string) => screen.findByRole('dialog', { name })
const LEAVING = 'لم تُحفظ الفاتورة'
const RETURNED = 'لديك فاتورة لم تُحفظ'
const drafts = () =>
  sent.filter(({ path }) => path === '/api/invoices/drafts').map(({ body }) => body as DraftRequest)
const stored = () => sessionStorage.getItem('unsaved-invoices') ?? ''
const ready = (name: string) => screen.findByRole('heading', { level: 1, name })

async function scan() {
  const products = await screen.findByRole('combobox', { name: 'أضف سلعة' })
  await userEvent.type(products, '111{Enter}')
  await waitFor(() => expect(products).toHaveValue(''))
}
async function signIn(as: CurrentUser) {
  next = as
  await userEvent.type(field('اسم المستخدم'), as.username)
  await userEvent.type(field('كلمة السر'), 'Mahal-2026-pass')
  await click('دخول')
}

describe('leaving an invoice that is not saved', () => {
  it('saves it as a draft, then goes on', async () => {
    await open('/invoices/new')
    await scan()
    await follow('السلع')
    expect(await dialog(LEAVING)).toHaveTextContent('المسودة ليست دينًا')
    expect(address()).toBe('/invoices/new')
    expect(drafts()).toEqual([])

    await userEvent.dblClick(screen.getByRole('button', { name: 'حفظ كمسودة' }))
    await ready('السلع')
    expect(drafts()).toEqual([
      {
        requestKey: expect.stringMatching(/^[\da-f-]{36}$/),
        version: null,
        customerId: null,
        invoiceDate: null,
        dueDate: null,
        firstPayment: null,
        items: [{ productId: 26, quantity: '1', unitPrice: '199.000', listPrice: '199.000' }],
      },
    ])
    expect(stored()).toBe('')
  })

  it('goes on without saving', async () => {
    await open('/invoices/new')
    await scan()
    await follow('السلع')
    await dialog(LEAVING)
    await click('ترك دون حفظ')
    await ready('السلع')
    expect(drafts()).toEqual([])
    expect(stored()).toBe('')
  })

  it('stays with everything typed, with the button and with Escape', async () => {
    await open('/invoices/new')
    await scan()
    await follow('السلع')
    await dialog(LEAVING)
    await click('البقاء في الصفحة')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    await follow('السلع')
    fireEvent(await dialog(LEAVING), new Event('cancel', { cancelable: true }))
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    expect(address()).toBe('/invoices/new')
    expect(field(`كمية ${phone.name}`)).toHaveValue('1')
  })

  it('asks from the review too, and with the back button', async () => {
    draft = opened({ firstPayment: null })
    await open('/invoices/drafts', 'مسودات الفواتير')
    await userEvent.click(await screen.findByRole('link', { name: 'إكمال مسودة محمد العلي' }))
    await userEvent.type(await screen.findByLabelText(/دفعة أولى/), '5')
    await click('مراجعة الفاتورة')
    await screen.findByRole('group', { name: 'تأكد من الفاتورة قبل الحفظ' })
    void router.navigate(-1)
    await dialog(LEAVING)
    await click('ترك دون حفظ')
    await ready('مسودات الفواتير')
  })

  it('asks nothing for an empty form, or after everything was removed again', async () => {
    await open('/invoices/new')
    await scan()
    expect(stored()).not.toBe('')
    await click(`إزالة ${phone.name}`)
    expect(stored()).toBe('')
    await follow('السلع')
    await ready('السلع')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })

  it('asks nothing after the invoice is saved', async () => {
    draft = opened({ firstPayment: { amount: '5', method: 'CASH' } })
    await open('/invoices/new?draft=7')
    await userEvent.type(await screen.findByLabelText(/دفعة أولى/), '1')
    await click('مراجعة الفاتورة')
    await click('حفظ الفاتورة')
    await screen.findByText('حُفظت الفاتورة 1043')
    expect(stored()).toBe('')
    await follow('السلع')
    await ready('السلع')
  })

  it('stays with the reason when the draft is not saved', async () => {
    saveDraft = () =>
      refusal(422, 'VALIDATION_FAILED', 'راجع الحقول المحددة ثم حاول مرة أخرى.', {
        'items[0].unitPrice': 'النص أطول من 30 حرفًا',
      })
    await open('/invoices/new')
    await scan()
    await follow('السلع')
    await dialog(LEAVING)
    await click('حفظ كمسودة')
    expect(await screen.findByText('النص أطول من 30 حرفًا')).toBeInTheDocument()
    expect(address()).toBe('/invoices/new')
    expect(stored()).not.toBe('')
  })

  it('warns the browser only while something is not saved', async () => {
    const isWarned = () => !fireEvent(window, new Event('beforeunload', { cancelable: true }))
    await open('/invoices/new')
    expect(isWarned()).toBe(false)
    await scan()
    expect(isWarned()).toBe(true)
    await click(`إزالة ${phone.name}`)
    expect(isWarned()).toBe(false)
  })
})

describe('signing out', () => {
  it('asks first, while the draft can still be saved', async () => {
    await open('/invoices/new')
    await scan()
    await click('خروج')
    await dialog(LEAVING)
    expect(sent).toEqual([])
    await click('البقاء في الصفحة')
    expect(user).toBe(owner)

    await click('خروج')
    await dialog(LEAVING)
    await click('حفظ كمسودة')
    await ready('تسجيل الدخول')
    expect(sent.map(({ path }) => path)).toEqual(['/api/invoices/drafts', '/api/auth/logout'])
    expect(stored()).toBe('')
  })

  it('leaves nothing in the browser', async () => {
    await open('/invoices/new')
    await scan()
    await click('خروج')
    await dialog(LEAVING)
    await click('ترك دون حفظ')
    await ready('تسجيل الدخول')
    expect(sessionStorage).toHaveLength(0)
  })
})

describe('after a reload or an ended session', () => {
  it('asks the same user, and opens the draft to go on', async () => {
    await open('/invoices/new')
    await scan()
    // No name and no phone
    expect(stored()).not.toContain('Samsung')

    await open('/invoices/new')
    expect(await dialog(RETURNED)).toHaveTextContent('عدد السلع فيها 1')
    await click('حفظ كمسودة')
    await waitFor(() => expect(address()).toBe('/invoices/new?draft=7'))
    expect(await screen.findByLabelText(`كمية ${phone.name}`)).toHaveValue('2')
    expect(drafts()[0].items).toHaveLength(1)
    expect(stored()).toBe('')
  })

  it('shows what was saved when the opened draft is opened again', async () => {
    await open('/invoices/new?draft=7')
    await userEvent.type(await screen.findByLabelText(/دفعة أولى/), '5')
    await open('/invoices/new?draft=7')
    await dialog(RETURNED)
    draft = opened({ version: 4, firstPayment: { amount: '505', method: 'CLIQ' } })
    await click('حفظ كمسودة')
    await waitFor(() => expect(field(/دفعة أولى/)).toHaveValue('505'))
    expect(drafts()[0]).toMatchObject({ requestKey: draft.requestKey, version: 3 })
  })

  it('asks once for a page that needs no invoice, and forgets it when told', async () => {
    await open('/invoices/new')
    await scan()
    await open('/products', 'السلع')
    await dialog(RETURNED)
    await click('ترك دون حفظ')
    expect(stored()).toBe('')
    await open('/products', 'السلع')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })

  it('asks again later after "not now", also before signing out', async () => {
    await open('/invoices/new')
    await scan()
    await open('/products', 'السلع')
    await dialog(RETURNED)
    await click('ليس الآن')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    await click('خروج')
    await dialog(RETURNED)
    await click('حفظ كمسودة')
    await ready('تسجيل الدخول')
    expect(drafts()).toHaveLength(1)
  })

  it('asks after the login when the session ended while the invoice was written', async () => {
    await open('/invoices/new')
    await scan()
    user = null
    // Any request finds it, and so does the save of the draft
    await follow('السلع')
    await dialog(LEAVING)
    await click('حفظ كمسودة')
    await ready('تسجيل الدخول')
    expect(address()).toBe('/login?from=%2Finvoices%2Fnew')

    await signIn(owner)
    await dialog(RETURNED)
    await click('حفظ كمسودة')
    await waitFor(() => expect(address()).toBe('/invoices/new?draft=7'))
    // The refused one and the saved one are the same form
    expect(drafts()[1]).toEqual(drafts()[0])
  })

  it('never shows it to another user, and removes it', async () => {
    await open('/invoices/new')
    await scan()
    user = null
    await follow('السلع')
    await dialog(LEAVING)
    await click('حفظ كمسودة')
    await ready('تسجيل الدخول')
    await signIn(seller)
    await ready('فاتورة جديدة')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(stored()).toBe('')
    expect(screen.queryByText(phone.name)).not.toBeInTheDocument()
  })

  it('works when the storage holds something else', async () => {
    sessionStorage.setItem('unsaved-invoices', '{"x":')
    await open('/invoices/new')
    await scan()
    expect(JSON.parse(stored())).toHaveLength(1)
  })
})

describe('an opened draft', () => {
  it('fills the form, and saves the invoice with the key of the draft', async () => {
    await open('/invoices/new?draft=7')
    expect(await screen.findByRole('combobox', { name: 'الزبون' })).toHaveValue(
      'محمد العلي، 0790000101',
    )
    expect(field(/دفعة أولى/)).toHaveValue('50')
    expect(screen.getByRole('radio', { name: 'كليك' })).toBeChecked()
    expect(field(/تاريخ الاستحقاق/)).toHaveValue('2027-01-25')
    expect(screen.getByText('من مسودة محفوظة. تُحذف المسودة عند حفظ الفاتورة.')).toBeInTheDocument()
    expect(screen.queryByText('راجع ما تغيّر منذ حفظ المسودة')).not.toBeInTheDocument()

    await click('مراجعة الفاتورة')
    await click('حفظ الفاتورة')
    await screen.findByText('حُفظت الفاتورة 1043')
    expect(sent[0]).toMatchObject({
      path: '/api/invoices',
      body: { requestKey: draft.requestKey, customerId: 5, dueDate: '2027-01-25' },
    })
  })

  it('is left without a question while nothing changed', async () => {
    await open('/invoices/new?draft=7')
    await screen.findByLabelText(/دفعة أولى/)
    await follow('السلع')
    await ready('السلع')
    expect(stored()).toBe('')
  })

  it('shows a stopped customer and product, a new price and another day', async () => {
    draft = opened({
      createdAt: '2026-12-25T20:00:00Z',
      customer: { id: 5, fullName: 'محمد العلي', phone: '0790000101', active: false },
      items: [
        { ...opened().items[0], listPrice: '210.000' },
        { ...opened().items[0], productId: 30, name: 'شاحن سريع', active: false },
      ],
    })
    await open('/invoices/new?draft=7')
    const changes = (await screen.findByText('راجع ما تغيّر منذ حفظ المسودة')).closest(
      '[role=alert]',
    )
    expect(changes).toHaveTextContent('الزبون محمد العلي موقوف الآن.')
    expect(changes).toHaveTextContent('السلعة شاحن سريع موقوفة الآن.')
    expect(changes).toHaveTextContent('تغيّر سعر Samsung Galaxy A17 من 199.000 إلى 210.000 د.أ')
    expect(changes).toHaveTextContent('كُتبت المسودة بتاريخ 25/12/2026، وتُسجل الفاتورة بتاريخ اليوم')
    // The price of the user stays, and the review asks about it (BR-18)
    expect(field(`سعر ${phone.name}`)).toHaveValue('199.000')

    await click('مراجعة الفاتورة')
    expect(screen.getByText('هذه السلعة موقوفة. أزلها من الفاتورة')).toBeInTheDocument()
    expect(sent).toEqual([])
    await click('إزالة شاحن سريع')
    expect(changes).not.toHaveTextContent('شاحن سريع')
    // A past date is allowed for a stopped customer, and has no price to compare
    fireEvent.change(field('تاريخ الفاتورة'), { target: { value: '2026-12-25' } })
    expect(screen.queryByText('راجع ما تغيّر منذ حفظ المسودة')).not.toBeInTheDocument()
  })

  it('leaves out what the user may not do any more', async () => {
    user = seller
    draft = opened({
      createdBy: { id: 2, fullName: 'سارة' },
      invoiceDate: '2026-12-20',
      customer: { id: 5, fullName: 'محمد العلي', phone: '0790000101', active: false },
    })
    await open('/invoices/new?draft=7')
    const changes = (await screen.findByText('راجع ما تغيّر منذ حفظ المسودة')).closest(
      '[role=alert]',
    )
    expect(changes).toHaveTextContent('أُزيلت الدفعة الأولى')
    expect(changes).toHaveTextContent('التاريخ السابق لمن لديه صلاحية كاملة فقط')
    expect(screen.getByRole('combobox', { name: 'الزبون' })).toHaveAccessibleDescription(
      'هذا الزبون موقوف. فعّله أو اختر زبونًا آخر',
    )
  })

  it('tells an admin whose draft it is', async () => {
    draft = opened({ createdBy: { id: 2, fullName: 'سارة' } })
    await open('/invoices/new?draft=7')
    expect(await screen.findByText(/من مسودة كتبها/)).toHaveTextContent('سارة')
  })

  it('that is gone says so', async () => {
    await open('/invoices/new?draft=99')
    expect(await screen.findByText(/المسودة غير موجودة/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'إعادة المحاولة' })).not.toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'المسودات' })).toBeInTheDocument()
  })

  it('that another tab changed is saved only as a new one', async () => {
    saveDraft = () => refusal(409, 'DRAFT_CHANGED', 'تغيّرت هذه المسودة في صفحة أخرى.')
    await open('/invoices/new?draft=7')
    await userEvent.type(await screen.findByLabelText(/دفعة أولى/), '5')
    await follow('السلع')
    await dialog(LEAVING)
    await click('حفظ كمسودة')
    await screen.findByText('تغيّرت هذه المسودة في صفحة أخرى.')
    saveDraft = () => Response.json({ id: 11 }, { status: 201 })
    await click('حفظ كمسودة جديدة')
    await ready('السلع')
    expect(drafts()[1]).toMatchObject({ version: null, customerId: 5 })
    expect(drafts()[1].requestKey).not.toBe(draft.requestKey)
    expect(stored()).toBe('')
  })

  it('whose invoice is saved already is not saved again', async () => {
    saveDraft = () => refusal(409, 'DRAFT_COMPLETED', 'حُفظت هذه الفاتورة سابقًا برقم 1043.')
    await open('/invoices/new?draft=7')
    await userEvent.type(await screen.findByLabelText(/دفعة أولى/), '5')
    await follow('السلع')
    await dialog(LEAVING)
    await click('حفظ كمسودة')
    await screen.findByText('حُفظت هذه الفاتورة سابقًا برقم 1043.')
    expect(screen.queryByRole('button', { name: /حفظ كمسودة/ })).not.toBeInTheDocument()
    await click('ترك دون حفظ')
    await ready('السلع')
  })
})

describe('the list of the drafts', () => {
  it('shows each draft, and who wrote it for an admin only', async () => {
    await open('/invoices/drafts', 'مسودات الفواتير')
    const [, first, second] = await screen.findAllByRole('row')
    expect(first).toHaveTextContent(/محمد العلي2398\.00026\/12\/2026، 10:00سارة/)
    expect(second).toHaveTextContent(/دون زبون0غير مكتمل/)

    user = seller
    await open('/invoices/drafts', 'مسودات الفواتير')
    await screen.findAllByRole('row')
    expect(screen.queryByRole('columnheader', { name: 'كتبها' })).not.toBeInTheDocument()
  })

  it('deletes only after a confirmation', async () => {
    await open('/invoices/drafts', 'مسودات الفواتير')
    const remove = await screen.findByRole('button', { name: 'حذف مسودة محمد العلي' })
    await userEvent.click(remove)
    await dialog('متأكد من حذف المسودة؟')
    await click('لا')
    expect(sent).toEqual([])

    await userEvent.click(remove)
    await userEvent.dblClick(screen.getByRole('button', { name: 'نعم، احذفها' }))
    const message = await screen.findByText('حُذفت المسودة: محمد العلي')
    expect(message.closest('[tabindex]')).toHaveFocus()
    expect(sent).toEqual([{ method: 'DELETE', path: '/api/invoices/drafts/7', body: null }])
    await waitFor(() => expect(remove).not.toBeInTheDocument())
  })

  it('shows the invoice that came back and was saved into it', async () => {
    await open('/invoices/new')
    await scan()
    lines = []
    await open('/invoices/drafts', 'مسودات الفواتير')
    await dialog(RETURNED)
    lines = [line]
    await click('حفظ كمسودة')
    expect(await screen.findByRole('link', { name: 'إكمال مسودة محمد العلي' })).toBeInTheDocument()
  })

  it('says why a draft that is gone was not deleted', async () => {
    lines = [{ ...line, id: 99 }]
    await open('/invoices/drafts', 'مسودات الفواتير')
    await userEvent.click(await screen.findByRole('button', { name: 'حذف مسودة محمد العلي' }))
    lines = []
    await click('نعم، احذفها')
    expect(await screen.findByText(/المسودة غير موجودة/)).toBeInTheDocument()
    expect(await screen.findByText('لا توجد مسودات.')).toBeInTheDocument()
  })

  it('is closed to a user who may not add invoices', async () => {
    user = { ...seller, permissions: ['INVOICES:view'] }
    await open('/invoices/drafts', 'لا تملك صلاحية')
    await open('/invoices', 'الفواتير')
    expect(screen.queryByRole('link', { name: 'المسودات' })).not.toBeInTheDocument()
  })
})
