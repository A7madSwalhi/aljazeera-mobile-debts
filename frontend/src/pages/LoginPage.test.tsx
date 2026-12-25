import { act, fireEvent, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { LoginPage } from './LoginPage.tsx'

const LOCKED = 'الحساب مقفل مؤقتًا بعد 5 محاولات. حاول بعد 15 دقيقة.'
const WRONG = 'اسم المستخدم أو كلمة السر غير صحيحة'

const fetchMock = vi.fn<typeof fetch>()
const logins = () => fetchMock.mock.calls.filter(([path]) => path === '/api/auth/login')
let router: ReturnType<typeof createMemoryRouter>

/** Every login gets a CSRF token first, then this answer. */
function answerLogin(answer: () => Response | Promise<Response>) {
  fetchMock.mockImplementation(async (path) =>
    path === '/api/auth/csrf'
      ? Response.json({ headerName: 'X-CSRF-TOKEN', token: 't' })
      : answer(),
  )
}
const accepted = () => new Response(null, { status: 204 })
const refused = (code: string, detail: string) => () =>
  Response.json({ code, detail }, { status: 422 })

const username = () => screen.getByLabelText('اسم المستخدم')
const password = () => screen.getByLabelText('كلمة السر')
const button = () => screen.getByRole('button', { name: 'دخول' })

function open(address = '/login') {
  router = createMemoryRouter(
    [
      { path: '/login', element: <LoginPage /> },
      { path: '*', element: <h1>صفحة</h1> },
    ],
    { initialEntries: ['/before', address] },
  )
  render(<RouterProvider router={router} />)
}

async function signIn(name = 'owner', secret = 'Mahal-2026-pass') {
  await userEvent.type(username(), name)
  await userEvent.type(password(), `${secret}{Enter}`)
}

beforeEach(() => vi.stubGlobal('fetch', fetchMock))
afterEach(() => {
  vi.useRealTimers()
  vi.unstubAllGlobals()
  fetchMock.mockReset()
  sessionStorage.clear()
})

describe('a correct password', () => {
  it.each([
    ['/login', '/'],
    ['/login?from=%2Fcustomers%3Fq%3D1', '/customers?q=1'],
    ['/login?from=%2F%2Fevil.example', '/'],
  ])('from %s opens %s', async (address, page) => {
    answerLogin(accepted)
    open(address)
    await signIn()
    await screen.findByRole('heading', { name: 'صفحة' })
    expect(router.createHref(router.state.location)).toBe(page)
    // The back button does not return to the login form
    await act(() => router.navigate(-1))
    expect(router.state.location.pathname).toBe('/before')
  })

  it('is sent once, as typed', async () => {
    let answer: (response: Response) => void = () => {}
    answerLogin(() => new Promise((resolve) => (answer = resolve)))
    open()
    await signIn('Owner', ' secret with spaces ')
    await userEvent.click(button())
    fireEvent.submit(button().closest('form')!)
    expect(button()).toHaveAttribute('aria-busy', 'true')
    expect(logins()).toHaveLength(1)
    expect(JSON.parse(String(logins()[0][1]?.body))).toEqual({
      username: 'Owner',
      password: ' secret with spaces ',
    })
    await act(async () => answer(accepted()))
  })
})

describe('a refusal', () => {
  it.each([
    ['', '', 'اسم المستخدم'],
    [' ', 'x', 'اسم المستخدم'],
    ['owner', '', 'كلمة السر'],
  ])('of name %j and password %j needs no request', async (name, secret, focused) => {
    open()
    if (name) await userEvent.type(username(), name)
    if (secret) await userEvent.type(password(), secret)
    await userEvent.click(button())
    expect(screen.getByRole('alert')).toHaveTextContent('أدخل اسم المستخدم وكلمة السر')
    expect(screen.getByLabelText(focused)).toHaveFocus()
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('shows the message of the server, keeps the fields and can be repeated', async () => {
    answerLogin(refused('BAD_CREDENTIALS', WRONG))
    open()
    await signIn()
    expect(await screen.findByRole('alert')).toHaveTextContent(WRONG)
    expect(username()).toHaveValue('owner')
    expect(password()).toHaveFocus()
    expect(button()).toBeEnabled()
    await userEvent.keyboard('{Enter}')
    expect(logins()).toHaveLength(2)
  })

  it('shows a lost connection', async () => {
    fetchMock.mockRejectedValue(new TypeError('Failed to fetch'))
    open()
    await signIn()
    expect(await screen.findByRole('alert')).toHaveTextContent('تعذر الاتصال بالنظام')
    expect(button()).toBeEnabled()
  })
})

describe('a locked account', () => {
  beforeEach(() => answerLogin(refused('ACCOUNT_LOCKED', LOCKED)))

  it('disables the button without losing the focus', async () => {
    open()
    await signIn()
    expect(await screen.findByText(LOCKED)).toBeInTheDocument()
    expect(button()).toBeDisabled()
    expect(username()).toHaveFocus()
    await userEvent.keyboard('{Enter}')
    expect(logins()).toHaveLength(1)
  })

  it.each(['اسم المستخدم', 'كلمة السر'])('can be tried again after typing in %s', async (label) => {
    open()
    await signIn()
    await screen.findByText(LOCKED)
    await userEvent.type(screen.getByLabelText(label), 'x')
    expect(screen.queryByText(LOCKED)).not.toBeInTheDocument()
    expect(button()).toBeEnabled()
  })

  it('can be tried again after a minute, without typing', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    open()
    await signIn()
    await screen.findByText(LOCKED)
    act(() => vi.advanceTimersByTime(50 * 1000))
    expect(button()).toBeDisabled()
    act(() => vi.advanceTimersByTime(10 * 1000))
    expect(button()).toBeEnabled()
    // Still true until the server says otherwise
    expect(screen.getByText(LOCKED)).toBeInTheDocument()
  })
})

it('shows and hides the password', async () => {
  open()
  const show = screen.getByRole('checkbox', { name: 'إظهار كلمة السر' })
  expect(password()).toHaveAttribute('type', 'password')
  await userEvent.click(show)
  expect(password()).toHaveAttribute('type', 'text')
  await userEvent.click(show)
  expect(password()).toHaveAttribute('type', 'password')
})
