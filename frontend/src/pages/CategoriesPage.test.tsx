import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { APP_ROUTE, type CurrentUser } from '../session.ts'
import { CategoriesPage } from './CategoriesPage.tsx'
import type { Category } from './CategoryForm.tsx'

const SEEN = '2026-12-27T08:00:00.123456Z'
const phones: Category = {
  id: 1,
  name: 'أجهزة خلوية',
  card: false,
  productCount: 210,
  updatedAt: SEEN,
}
const cards: Category = { id: 2, name: 'بطاقات صوت', card: true, productCount: 9, updatedAt: SEEN }
const repairs: Category = { id: 6, name: 'صيانة', card: false, productCount: 0, updatedAt: SEEN }

const fetchMock = vi.fn<typeof fetch>()
/** The answer to a change, and what was sent. */
let changeAnswer: () => Response | Promise<Response>
let sent: { method?: string; path: string; body?: unknown }[]
let rows: Category[]
let listed: number

beforeEach(() => {
  sent = []
  listed = 0
  rows = [phones, cards, repairs]
  changeAnswer = () => new Response(null, { status: 204 })
  vi.stubGlobal('fetch', fetchMock)
  fetchMock.mockImplementation(async (input, init) => {
    const path = String(input)
    if (path === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 't' })
    if (init?.method === 'GET') {
      listed++
      return Response.json(rows)
    }
    sent.push({
      method: init?.method,
      path,
      ...(init?.body ? { body: JSON.parse(String(init.body)) } : {}),
    })
    return changeAnswer()
  })
})
afterEach(() => {
  vi.unstubAllGlobals()
  fetchMock.mockReset()
})

function show(role: CurrentUser['role'] = 'ADMIN', permissions: string[] = []) {
  const user = { id: 1, username: 'sara', fullName: 'سارة', mustChangePassword: false }
  const router = createMemoryRouter([
    {
      id: APP_ROUTE,
      path: '/',
      loader: () => ({ ...user, role, permissions }),
      hydrateFallbackElement: <></>,
      element: <CategoriesPage title="التصنيفات" />,
    },
  ])
  render(<RouterProvider router={router} />)
}
async function open(role?: CurrentUser['role'], permissions?: string[]) {
  show(role, permissions)
  await screen.findByRole('table')
}

const button = (name: string) => screen.getByRole('button', { name })
const click = (name: string) => userEvent.click(button(name))
const add = () => click('إضافة تصنيف')
const nameField = () => screen.getByRole('textbox')
const cardBox = () => screen.getByRole('checkbox', { name: 'تصنيف بطاقات شحن' })
const refuse = (status: number, code: string, detail: string, errors = {}) => {
  changeAnswer = () => Response.json({ code, detail, errors }, { status })
}

// ---- list

it('lists every category with the number of its products', async () => {
  await open()
  const row = (name: RegExp) => within(screen.getByRole('row', { name }))
  expect(row(/أجهزة خلوية/).getAllByRole('cell')[0]).toHaveTextContent('210')
  expect(row(/أجهزة خلوية/).queryByText('بطاقات شحن')).not.toBeInTheDocument()
  expect(row(/بطاقات صوت/).getAllByRole('cell')[0]).toHaveTextContent('9')
  expect(row(/بطاقات صوت/).getByText('بطاقات شحن')).toBeInTheDocument()
  expect(row(/صيانة/).getAllByRole('cell')[0]).toHaveTextContent('0')
})

it('offers to delete only an empty category', async () => {
  await open()
  expect(screen.getAllByRole('button', { name: /^تعديل الاسم/ })).toHaveLength(3)
  expect(screen.getAllByRole('button', { name: /^حذف/ })).toEqual([button('حذف صيانة')])
})

it('says so when there is nothing', async () => {
  rows = []
  show()
  expect(await screen.findByText('لا توجد تصنيفات بعد.')).toBeInTheDocument()
})

it('offers to load the list again', async () => {
  fetchMock.mockRejectedValueOnce(new TypeError('Failed to fetch'))
  show()
  expect(await screen.findByRole('alert')).toHaveTextContent('تعذر الاتصال بالنظام')
  await click('إعادة المحاولة')
  expect(await screen.findByRole('table')).toBeInTheDocument()
})

// ---- permissions

it('shows a viewer the list alone', async () => {
  await open('VIEWER')
  expect(screen.queryByRole('textbox')).not.toBeInTheDocument()
  expect(screen.queryByRole('button')).not.toBeInTheDocument()
  expect(screen.queryByRole('columnheader', { name: 'الإجراء' })).not.toBeInTheDocument()
})

it('shows who may only add the form alone', async () => {
  await open('CUSTOM', ['PRODUCTS:view', 'PRODUCTS:create'])
  expect(screen.getAllByRole('button')).toEqual([button('إضافة تصنيف')])
})

it('shows who may only edit the form of an existing category', async () => {
  await open('CUSTOM', ['PRODUCTS:view', 'PRODUCTS:edit'])
  expect(screen.queryByRole('textbox')).not.toBeInTheDocument()
  await click('تعديل الاسم: صيانة')
  expect(nameField()).toHaveValue('صيانة')
  await click('رجوع')
  expect(screen.queryByRole('textbox')).not.toBeInTheDocument()
})

// ---- add

it('adds a card category, then says so, clears the form and loads the list again', async () => {
  await open()
  expect(nameField()).toHaveAccessibleName('تصنيف جديد')
  expect(cardBox()).not.toBeChecked()
  await userEvent.type(nameField(), ' بطاقات ألعاب ')
  await userEvent.click(cardBox())
  await add()

  const message = await screen.findByText('أُضيف التصنيف بطاقات ألعاب')
  expect(message.closest('[tabindex]')).toHaveFocus()
  expect(sent).toEqual([
    { method: 'POST', path: '/api/categories', body: { name: 'بطاقات ألعاب', card: true } },
  ])
  expect(nameField()).toHaveValue('')
  expect(cardBox()).not.toBeChecked()
  await waitFor(() => expect(listed).toBe(2))
})

it.each([
  ['   ', 'اكتب اسم التصنيف'],
  ['ش'.repeat(101), 'الاسم 100 حرف على الأكثر'],
])('refuses a wrong name before sending', async (name, message) => {
  await open()
  await userEvent.type(nameField(), name)
  await add()
  expect(nameField()).toHaveFocus()
  expect(nameField()).toHaveAccessibleDescription(message)
  expect(sent).toEqual([])
  await userEvent.type(nameField(), 'x')
  expect(screen.queryByText(message)).not.toBeInTheDocument()
})

it('shows a taken name under the field and keeps what was typed', async () => {
  const taken = 'يوجد تصنيف بهذا الاسم'
  refuse(409, 'CATEGORY_NAME_TAKEN', taken, { name: taken })
  await open()
  await userEvent.type(nameField(), 'صيانة')
  await add()
  expect(await screen.findByText(taken)).toBeInTheDocument()
  expect(nameField()).toHaveAccessibleDescription(taken)
  expect(nameField()).toHaveFocus()
  expect(nameField()).toHaveValue('صيانة')
})

it('adds once for two clicks', async () => {
  let answer: (response: Response) => void = () => {}
  changeAnswer = () => new Promise((resolve) => (answer = resolve))
  await open()
  await userEvent.type(nameField(), 'شواحن')
  await add()
  await add()
  await waitFor(() => expect(sent).toHaveLength(1))
  answer(new Response(null, { status: 204 }))
  expect(await screen.findByText('أُضيف التصنيف شواحن')).toBeInTheDocument()
  expect(sent).toHaveLength(1)
})

// ---- edit

it('renames a category with products, whose card option is fixed', async () => {
  await open()
  await click('تعديل الاسم: بطاقات صوت')
  expect(nameField()).toHaveFocus()
  expect(nameField()).toHaveAccessibleName('الاسم الجديد للتصنيف')
  expect(cardBox()).toBeChecked()
  expect(cardBox()).toBeDisabled()
  expect(cardBox()).toHaveAccessibleDescription('لا يتغير خيار بطاقات الشحن لأن في التصنيف سلعًا.')

  await userEvent.type(nameField(), ' زين')
  await click('حفظ الاسم')
  expect(await screen.findByText('حُفظ التصنيف بطاقات صوت زين')).toBeInTheDocument()
  expect(sent).toEqual([
    {
      method: 'PUT',
      path: '/api/categories/2',
      body: { name: 'بطاقات صوت زين', card: true, updatedAt: SEEN },
    },
  ])
  expect(nameField()).toHaveAccessibleName('تصنيف جديد')
  expect(nameField()).toHaveValue('')
})

it('changes the card option of an empty category', async () => {
  await open()
  await click('تعديل الاسم: صيانة')
  await userEvent.click(cardBox())
  await click('حفظ الاسم')
  expect(await screen.findByText('حُفظ التصنيف صيانة')).toBeInTheDocument()
  expect(sent[0].body).toEqual({ name: 'صيانة', card: true, updatedAt: SEEN })
})

it('keeps the form when a product arrived before the save', async () => {
  const full = 'لا يتغير خيار بطاقات الشحن لتصنيف فيه سلع. عدد السلع: 1'
  refuse(422, 'CATEGORY_NOT_EMPTY', full)
  await open()
  await click('تعديل الاسم: صيانة')
  await userEvent.click(cardBox())
  await click('حفظ الاسم')
  expect(await screen.findByRole('alert')).toHaveTextContent(full)
  expect(nameField()).toHaveValue('صيانة')
})

it('goes back to the button without saving', async () => {
  await open()
  await click('تعديل الاسم: بطاقات صوت')
  await click('تعديل الاسم: صيانة')
  expect(nameField()).toHaveValue('صيانة')
  await click('رجوع')
  expect(button('تعديل الاسم: صيانة')).toHaveFocus()
  expect(nameField()).toHaveValue('')
  expect(sent).toEqual([])
})

const CHANGED = 'عدّل مستخدم آخر هذا التصنيف بعد أن فتحته، ولم يُحفظ تعديلك.'
/** Someone else renamed it and made it a card category. */
function changedByOthers() {
  const current = { name: 'صيانة سريعة', card: true, updatedAt: '2026-12-27T09:00:00Z' }
  changeAnswer = () =>
    (sent.at(-1)!.body as Category).updatedAt === current.updatedAt
      ? new Response(null, { status: 204 })
      : Response.json(
          { code: 'CATEGORY_CHANGED', detail: CHANGED, data: { current } },
          { status: 409 },
        )
}

it('keeps a refused edit, shows what is saved now, and then saves on purpose', async () => {
  changedByOthers()
  await open()
  await click('تعديل الاسم: صيانة')
  await userEvent.type(nameField(), ' الأجهزة')
  await click('حفظ الاسم')
  const message = await screen.findByText(CHANGED)
  expect(message.closest('[tabindex]')).toHaveFocus()
  expect(nameField()).toHaveValue('صيانة الأجهزة')
  const lines = within(message.closest('[role=alert]')!).getAllByRole('listitem')
  expect(lines.map((line) => line.textContent)).toEqual([
    'اسم التصنيف: المحفوظ الآن صيانة سريعة، وفي نموذجك صيانة الأجهزة',
    'تصنيف بطاقات شحن: المحفوظ الآن نعم، وفي نموذجك لا',
  ])
  // Neither Enter on the message nor the rest of a double click saves it unread
  await userEvent.keyboard('{Enter}')
  fireEvent.click(button('حفظ ما في النموذج'), { detail: 2 })
  await act(async () => {})
  expect(sent).toHaveLength(1)

  await click('حفظ ما في النموذج')
  expect(await screen.findByText('حُفظ التصنيف صيانة الأجهزة')).toBeInTheDocument()
  expect(sent[1].body).toEqual({
    name: 'صيانة الأجهزة',
    card: false,
    updatedAt: '2026-12-27T09:00:00Z',
  })
})

it('takes the saved values instead of the typed ones', async () => {
  changedByOthers()
  await open()
  await click('تعديل الاسم: صيانة')
  await userEvent.type(nameField(), ' الأجهزة')
  await click('حفظ الاسم')
  await screen.findByText(CHANGED)
  await click('أخذ البيانات المحفوظة')
  expect(nameField()).toHaveValue('صيانة سريعة')
  expect(nameField()).toHaveFocus()
  expect(cardBox()).toBeChecked()
  expect(screen.getByText('ما في نموذجك يطابق المحفوظ الآن.')).toBeInTheDocument()
})

// ---- delete

it('deletes only after the confirmation', async () => {
  await open()
  await click('تعديل الاسم: صيانة')
  await click('حذف صيانة')
  expect(screen.getByRole('dialog', { name: 'متأكد من حذف التصنيف صيانة؟' })).toBeInTheDocument()
  expect(sent).toEqual([])

  await userEvent.dblClick(button('نعم، احذفه'))
  const message = await screen.findByText('حُذف التصنيف صيانة')
  expect(message.closest('[tabindex]')).toHaveFocus()
  expect(sent).toEqual([{ method: 'DELETE', path: '/api/categories/6' }])
  // Its open form is gone too
  expect(nameField()).toHaveValue('')
  await waitFor(() => expect(listed).toBe(2))
})

it('deletes nothing when the answer is no', async () => {
  await open()
  await click('حذف صيانة')
  await click('لا')
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  expect(sent).toEqual([])
})

it('says why a category is not deleted and shows the new number', async () => {
  const full = 'لا يُحذف تصنيف فيه سلع. عدد السلع: 1'
  refuse(422, 'CATEGORY_NOT_EMPTY', full)
  await open()
  rows = [{ ...repairs, productCount: 1 }]
  await click('حذف صيانة')
  await click('نعم، احذفه')
  const alert = await screen.findByRole('alert')
  expect(alert).toHaveTextContent(full)
  expect(alert.parentElement).toHaveFocus()
  await waitFor(() =>
    expect(screen.queryByRole('button', { name: 'حذف صيانة' })).not.toBeInTheDocument(),
  )
})
