import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { User } from './UserForm.tsx'
import { UsersPage } from './UsersPage.tsx'

const SEEN = '2026-12-27T08:00:00.123456Z'
const owner: User = {
  id: 1,
  username: 'owner',
  fullName: 'صاحب المحل',
  role: 'ADMIN',
  active: true,
  permissions: [],
  updatedAt: SEEN,
}
const sales: User = {
  id: 2,
  username: 'sales',
  fullName: 'موظف المبيعات',
  role: 'CUSTOM',
  active: true,
  permissions: ['CUSTOMERS:view', 'CUSTOMERS:create', 'PRODUCTS:view'],
  updatedAt: SEEN,
}
const former: User = {
  id: 3,
  username: 'old.staff',
  fullName: 'موظف سابق',
  role: 'VIEWER',
  active: false,
  permissions: [],
  updatedAt: SEEN,
}

const fetchMock = vi.fn<typeof fetch>()
/** The answer to a change, and what was sent. */
let changeAnswer: () => Response | Promise<Response>
let sent: { method?: string; path: string; body: unknown }[]
let listed: number

beforeEach(() => {
  sent = []
  listed = 0
  changeAnswer = () => new Response(null, { status: 204 })
  vi.stubGlobal('fetch', fetchMock)
  fetchMock.mockImplementation(async (input, init) => {
    const path = String(input)
    if (path === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 't' })
    if (init?.method === 'GET') {
      listed++
      return Response.json([owner, sales, former])
    }
    sent.push({ method: init?.method, path, body: JSON.parse(String(init?.body)) })
    return changeAnswer()
  })
})
afterEach(() => {
  vi.unstubAllGlobals()
  fetchMock.mockReset()
})

function show() {
  const router = createMemoryRouter([{ path: '/', element: <UsersPage title="المستخدمون" /> }])
  render(<RouterProvider router={router} />)
}
async function open() {
  show()
  await screen.findByRole('row', { name: /owner/ })
}

const button = (name: string) => screen.getByRole('button', { name })
const click = (name: string) => userEvent.click(button(name))
const field = (label: string) => screen.getByLabelText(label)
const box = (name: string) => screen.getByRole('checkbox', { name })
const save = () => click('حفظ المستخدم')
const refuse = (status: number, code: string, detail: string, errors = {}) => {
  changeAnswer = () => Response.json({ code, detail, errors }, { status })
}

it('lists every user with the role, the permissions and the status', async () => {
  await open()
  const cells = (name: RegExp) =>
    within(screen.getByRole('row', { name }))
      .getAllByRole('cell')
      .slice(0, 3)
      .map((cell) => cell.textContent)
  expect(cells(/owner/)).toEqual(['صلاحية كاملة', 'كل الأقسام', 'فعال'])
  expect(cells(/sales/)).toEqual(['صلاحيات مخصصة', '2 من 6 أقسام', 'فعال'])
  expect(cells(/old\.staff/)).toEqual(['مشاهدة فقط', 'مشاهدة كل الأقسام', 'موقوف'])
})

it('adds a user, then says so and loads the list again', async () => {
  await open()
  await click('إضافة مستخدم')
  expect(screen.getByRole('heading', { name: 'مستخدم جديد' })).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'إضافة مستخدم' })).not.toBeInTheDocument()
  expect(field('الاسم')).toHaveFocus()
  expect(screen.getByRole('radio', { name: 'مشاهدة فقط' })).toBeChecked()

  await userEvent.type(field('الاسم'), ' سارة ')
  await userEvent.type(field('اسم المستخدم'), 'Sara')
  await userEvent.type(field('كلمة السر'), 'Temporary-2026')
  await save()

  const message = await screen.findByText('أُضيف حساب سارة')
  expect(message.closest('[tabindex]')).toHaveFocus()
  expect(sent).toEqual([
    {
      method: 'POST',
      path: '/api/users',
      body: {
        fullName: 'سارة',
        username: 'sara',
        password: 'Temporary-2026',
        role: 'VIEWER',
        permissions: [],
      },
    },
  ])
  await waitFor(() => expect(listed).toBe(2))
  expect(screen.queryByRole('heading', { name: 'مستخدم جديد' })).not.toBeInTheDocument()
})

it('edits a user and their permissions without a new password', async () => {
  await open()
  await click('تعديل موظف المبيعات')
  expect(screen.getByRole('heading', { name: 'تعديل حساب موظف المبيعات' })).toBeInTheDocument()
  expect(field('اسم المستخدم')).toHaveValue('sales')
  expect(field('كلمة سر جديدة (اختياري)')).toHaveValue('')
  expect(box('إضافة الزبائن')).toBeChecked()
  expect(screen.getAllByText('غير متاح')).toHaveLength(4)

  await userEvent.click(box('تعديل الدفعات'))
  expect(box('مشاهدة الدفعات')).toBeChecked()
  await userEvent.click(box('مشاهدة الزبائن'))
  expect(box('إضافة الزبائن')).not.toBeChecked()
  await save()

  expect(await screen.findByText('حُفظ حساب موظف المبيعات')).toBeInTheDocument()
  expect(sent).toEqual([
    {
      method: 'PUT',
      path: '/api/users/2',
      body: {
        fullName: 'موظف المبيعات',
        username: 'sales',
        password: null,
        role: 'CUSTOM',
        permissions: ['PRODUCTS:view', 'PAYMENTS:view', 'PAYMENTS:edit'],
        updatedAt: SEEN,
      },
    },
  ])
})

const CHANGED = 'عدّل مستخدم آخر هذا الحساب بعد أن فتحته، ولم يُحفظ تعديلك.'
/** Another ADMIN took a permission away. Every edit from an older moment is refused. */
function changedByOthers(change: Partial<User> = {}) {
  const current = {
    fullName: sales.fullName,
    username: sales.username,
    role: sales.role,
    permissions: ['CUSTOMERS:view'],
    updatedAt: '2026-12-27T09:00:00Z',
    ...change,
  }
  changeAnswer = () =>
    (sent.at(-1)!.body as User).updatedAt === current.updatedAt
      ? new Response(null, { status: 204 })
      : Response.json({ code: 'USER_CHANGED', detail: CHANGED, data: { current } }, { status: 409 })
}
const differences = (message: HTMLElement) =>
  within(message.closest<HTMLElement>('[role=alert]')!)
    .getAllByRole('listitem')
    .map((line) => line.textContent)

it('keeps a refused edit, shows the permissions saved now, and then saves on purpose', async () => {
  changedByOthers()
  await open()
  await click('تعديل موظف المبيعات')
  await userEvent.type(field('الاسم'), ' الأول')
  await save()
  const message = await screen.findByText(CHANGED)
  expect(message.closest('[tabindex]')).toHaveFocus()
  expect(field('الاسم')).toHaveValue('موظف المبيعات الأول')
  expect(differences(message)).toEqual([
    'الاسم: المحفوظ الآن موظف المبيعات، وفي نموذجك موظف المبيعات الأول',
    'صلاحيات الزبائن: المحفوظ الآن مشاهدة، وفي نموذجك مشاهدة وإضافة',
    'صلاحيات السلع والتصنيفات: المحفوظ الآن لا شيء، وفي نموذجك مشاهدة',
  ])
  // Neither Enter on the message nor the rest of a double click saves it unread
  await userEvent.keyboard('{Enter}')
  fireEvent.click(button('حفظ ما في النموذج'), { detail: 2 })
  await act(async () => {})
  expect(sent).toHaveLength(1)

  await click('حفظ ما في النموذج')
  expect(await screen.findByText('حُفظ حساب موظف المبيعات الأول')).toBeInTheDocument()
  expect(sent[1].body).toMatchObject({
    fullName: 'موظف المبيعات الأول',
    permissions: sales.permissions,
    updatedAt: '2026-12-27T09:00:00Z',
  })
})

it('takes the saved account instead of the typed one', async () => {
  changedByOthers({ username: 'sales.2', role: 'VIEWER', permissions: [] })
  await open()
  await click('تعديل موظف المبيعات')
  await userEvent.type(field('كلمة سر جديدة (اختياري)'), 'Temporary-2026')
  await save()
  expect(differences(await screen.findByText(CHANGED))).toEqual([
    'اسم المستخدم: المحفوظ الآن sales.2، وفي نموذجك sales',
    'نوع الحساب: المحفوظ الآن مشاهدة فقط، وفي نموذجك صلاحيات مخصصة',
  ])
  await click('أخذ البيانات المحفوظة')
  expect(field('الاسم')).toHaveFocus()
  expect(field('اسم المستخدم')).toHaveValue('sales.2')
  expect(field('كلمة سر جديدة (اختياري)')).toHaveValue('')
  expect(screen.getByRole('radio', { name: 'مشاهدة فقط' })).toBeChecked()
  expect(screen.getByText('ما في نموذجك يطابق المحفوظ الآن.')).toBeInTheDocument()
})

it('starts again when another user is opened', async () => {
  await open()
  await click('تعديل موظف المبيعات')
  await userEvent.type(field('كلمة سر جديدة (اختياري)'), 'Temporary-2026')
  await click('تعديل موظف سابق')
  expect(field('اسم المستخدم')).toHaveValue('old.staff')
  expect(field('كلمة سر جديدة (اختياري)')).toHaveValue('')
  expect(screen.queryByRole('checkbox')).not.toBeInTheDocument()
})

it('goes back to the button without saving', async () => {
  await open()
  await click('إضافة مستخدم')
  await click('رجوع')
  expect(button('إضافة مستخدم')).toHaveFocus()
  expect(sent).toEqual([])
})

it('shows the mistakes before sending', async () => {
  await open()
  await click('إضافة مستخدم')
  await userEvent.click(screen.getByRole('radio', { name: 'صلاحيات مخصصة' }))
  await save()
  expect(field('الاسم')).toHaveFocus()
  for (const text of [
    'اكتب الاسم',
    'اسم المستخدم من 3 إلى 30 حرفًا إنجليزيًا أو رقمًا',
    'كلمة السر 10 أحرف على الأقل',
    'اختر صلاحية واحدة على الأقل',
  ])
    expect(screen.getByText(text)).toBeInTheDocument()
  expect(sent).toEqual([])
})

it('shows a taken username once, under its field', async () => {
  const taken = 'اسم المستخدم مستخدم لحساب آخر'
  refuse(409, 'USERNAME_TAKEN', taken, { username: taken })
  await open()
  await click('تعديل موظف سابق')
  await save()
  expect(await screen.findByText(taken)).toBeInTheDocument()
  expect(field('اسم المستخدم')).toHaveFocus()
  expect(field('اسم المستخدم')).toHaveAccessibleDescription(taken)
})

it('keeps the form when the server refuses the save', async () => {
  const last = 'هذا آخر حساب بصلاحية كاملة، ولا يمكن تغيير نوعه'
  refuse(422, 'LAST_ADMIN', last)
  await open()
  await click('تعديل صاحب المحل')
  await userEvent.click(screen.getByRole('radio', { name: 'مشاهدة فقط' }))
  await save()
  expect(await screen.findByRole('alert')).toHaveTextContent(last)
  expect(field('الاسم')).toHaveValue('صاحب المحل')
  expect(button('حفظ المستخدم')).not.toHaveAttribute('aria-busy')
})

it('saves once for two clicks', async () => {
  let answer: (response: Response) => void = () => {}
  changeAnswer = () => new Promise((resolve) => (answer = resolve))
  await open()
  await click('تعديل موظف سابق')
  await save()
  await save()
  await waitFor(() => expect(sent).toHaveLength(1))
  answer(new Response(null, { status: 204 }))
  expect(await screen.findByText('حُفظ حساب موظف سابق')).toBeInTheDocument()
  expect(sent).toHaveLength(1)
})

it.each([
  ['إضافة مستخدم', 'كلمة السر'],
  ['تعديل موظف المبيعات', 'كلمة سر جديدة (اختياري)'],
])('says that the password is temporary: %s', async (name, label) => {
  const note = 'مؤقتة، ويغيّرها المستخدم عند أول دخول'
  await open()
  await click(name)
  expect(field(label)).toHaveAccessibleDescription(note)
  await userEvent.type(field(label), 'short')
  await save()
  expect(field(label)).toHaveAccessibleDescription(`${note} كلمة السر 10 أحرف على الأقل`)
})

it('activates a user with one click', async () => {
  await open()
  await click('تفعيل موظف سابق')
  expect(await screen.findByRole('status')).toHaveTextContent('فُعّل حساب موظف سابق')
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  expect(sent).toEqual([{ method: 'POST', path: '/api/users/3/status', body: { active: true } }])
})

it('deactivates a user only after the confirmation', async () => {
  await open()
  await click('إيقاف موظف المبيعات')
  expect(
    screen.getByRole('dialog', { name: 'متأكد من إيقاف حساب موظف المبيعات؟' }),
  ).toBeInTheDocument()
  expect(sent).toEqual([])

  await userEvent.dblClick(button('نعم، أوقفه'))
  const message = await screen.findByText('أُوقف حساب موظف المبيعات')
  expect(message.closest('[tabindex]')).toHaveFocus()
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  expect(sent).toEqual([{ method: 'POST', path: '/api/users/2/status', body: { active: false } }])
})

it('leaves the user active when the answer is no', async () => {
  await open()
  await click('إيقاف موظف المبيعات')
  await click('لا')
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  expect(sent).toEqual([])
})

it('says why the last ADMIN is not deactivated', async () => {
  const last = 'لا يمكن إيقاف آخر حساب بصلاحية كاملة'
  refuse(422, 'LAST_ADMIN', last)
  await open()
  await click('إيقاف صاحب المحل')
  await click('نعم، أوقفه')
  const alert = await screen.findByRole('alert')
  expect(alert).toHaveTextContent(last)
  expect(alert.parentElement).toHaveFocus()
})

it('offers to load the list again', async () => {
  fetchMock.mockRejectedValueOnce(new TypeError('Failed to fetch'))
  show()
  expect(await screen.findByRole('alert')).toHaveTextContent('تعذر الاتصال بالنظام')
  await click('إعادة المحاولة')
  expect(await screen.findByRole('row', { name: /owner/ })).toBeInTheDocument()
})
