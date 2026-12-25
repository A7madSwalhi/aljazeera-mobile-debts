import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { SetupPage } from './SetupPage.tsx'

const PASSWORD = 'Mahal-2026-pass'
const fetchMock = vi.fn<typeof fetch>()
const posts = () => fetchMock.mock.calls.filter(([, options]) => options?.method === 'POST')

/** Every request gets a CSRF token first, then this answer. */
function answerPost(answer: () => Response | Promise<Response>) {
  fetchMock.mockImplementation(async (path) =>
    path === '/api/auth/csrf'
      ? Response.json({ headerName: 'X-CSRF-TOKEN', token: 't' })
      : answer(),
  )
}

const problem = (status: number, body: object) => () => Response.json(body, { status })

const input = (label: string) => screen.getByLabelText(label)
const submit = () => screen.getByRole('button', { name: 'إنشاء الحساب' })

async function fill(values: Record<string, string> = {}) {
  const all = {
    الاسم: 'صاحب المحل',
    'اسم المستخدم بالإنجليزية': 'Owner',
    'كلمة السر': PASSWORD,
    'تأكيد كلمة السر': PASSWORD,
    ...values,
  }
  for (const [label, value] of Object.entries(all)) {
    await userEvent.clear(input(label))
    if (value) await userEvent.type(input(label), value)
  }
}

let router: ReturnType<typeof createMemoryRouter>

beforeEach(() => {
  vi.stubGlobal('fetch', fetchMock)
  router = createMemoryRouter(
    [
      { path: '/setup', element: <SetupPage loginPath="/login" /> },
      { path: '/login', element: <h1>تسجيل الدخول</h1> },
    ],
    { initialEntries: ['/setup'] },
  )
  render(<RouterProvider router={router} />)
})
afterEach(() => {
  vi.unstubAllGlobals()
  fetchMock.mockReset()
})

describe('success', () => {
  it('creates the account and leads to the login', async () => {
    answerPost(() => new Response(null, { status: 204 }))
    await fill()
    await userEvent.keyboard('{Enter}')

    const message = await screen.findByRole('status')
    expect(message).toHaveTextContent('تم إنشاء الحساب بصلاحية كاملة')
    expect(message).toHaveFocus()
    expect(posts()).toHaveLength(1)
    expect(posts()[0][0]).toBe('/api/setup')
    expect(JSON.parse(posts()[0][1]!.body as string)).toEqual({
      fullName: 'صاحب المحل',
      username: 'owner',
      password: PASSWORD,
    })
    await userEvent.click(screen.getByRole('link', { name: 'تسجيل الدخول' }))
    expect(router.state.location.pathname).toBe('/login')
  })

  it('sends one request for a double click', async () => {
    let finish: (answer: Response) => void = () => {}
    answerPost(() => new Promise((resolve) => (finish = resolve)))
    await fill()
    await userEvent.dblClick(submit())
    await userEvent.type(input('الاسم'), '{Enter}')
    expect(submit()).toHaveAttribute('aria-busy', 'true')
    finish(new Response(null, { status: 204 }))
    await screen.findByRole('status')
    expect(posts()).toHaveLength(1)
  })
})

describe('mistakes', () => {
  it('shows every one under its field, moves to the first, and sends nothing', async () => {
    await userEvent.click(submit())
    expect(input('الاسم')).toHaveAccessibleDescription('اكتب الاسم')
    expect(input('الاسم')).toHaveFocus()
    expect(input('اسم المستخدم بالإنجليزية')).toHaveAccessibleDescription(/من 3 إلى 30/)
    expect(input('كلمة السر')).toHaveAccessibleDescription('كلمة السر 10 أحرف على الأقل')
    expect(input('تأكيد كلمة السر')).toBeValid()
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('compares the two passwords, and forgets the mistake while typing', async () => {
    await fill({ 'تأكيد كلمة السر': `${PASSWORD}x` })
    await userEvent.click(submit())
    expect(input('تأكيد كلمة السر')).toHaveAccessibleDescription('كلمتا السر غير متطابقتين')
    expect(input('تأكيد كلمة السر')).toHaveFocus()
    await userEvent.type(input('كلمة السر'), 'x')
    expect(input('تأكيد كلمة السر')).toBeValid()
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('shows what the server refused, and keeps what was typed', async () => {
    answerPost(
      problem(422, {
        code: 'VALIDATION_FAILED',
        detail: 'راجع الحقول المحددة ثم حاول مرة أخرى.',
        errors: { username: 'اسم غير مقبول' },
      }),
    )
    await fill()
    await userEvent.click(submit())
    expect(await screen.findByText('راجع الحقول المحددة ثم حاول مرة أخرى.')).toBeInTheDocument()
    expect(input('اسم المستخدم بالإنجليزية')).toHaveAccessibleDescription('اسم غير مقبول')
    expect(input('اسم المستخدم بالإنجليزية')).toHaveFocus()
    expect(input('كلمة السر')).toHaveValue(PASSWORD)
  })

  it('can be sent again after a lost connection', async () => {
    fetchMock.mockRejectedValue(new TypeError('Failed to fetch'))
    await fill()
    await userEvent.click(submit())
    expect(await screen.findByRole('alert')).toHaveTextContent('تعذر الاتصال بالنظام')
    answerPost(() => new Response(null, { status: 204 }))
    await userEvent.click(submit())
    expect(await screen.findByRole('status')).toBeInTheDocument()
  })
})

it('opens the login when someone else finished the setup first', async () => {
  answerPost(problem(409, { code: 'SETUP_DONE', detail: 'تم إعداد النظام سابقًا.' }))
  await fill()
  await userEvent.click(submit())
  expect(await screen.findByRole('heading', { name: 'تسجيل الدخول' })).toBeInTheDocument()
  expect(router.state.location.pathname).toBe('/login')
})

it('shows and hides both passwords', async () => {
  const types = () => ['كلمة السر', 'تأكيد كلمة السر'].map((l) => input(l).getAttribute('type'))
  expect(types()).toEqual(['password', 'password'])
  await userEvent.click(screen.getByRole('checkbox', { name: 'إظهار كلمة السر' }))
  expect(types()).toEqual(['text', 'text'])
  await userEvent.click(screen.getByRole('checkbox', { name: 'إظهار كلمة السر' }))
  expect(types()).toEqual(['password', 'password'])
})
