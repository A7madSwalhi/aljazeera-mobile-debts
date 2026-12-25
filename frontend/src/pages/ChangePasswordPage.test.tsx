import { act, fireEvent, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { ChangePasswordPage } from './ChangePasswordPage.tsx'

const CURRENT = 'Mahal-2026-pass'
const NEW = ' new secret 2026 '

const fetchMock = vi.fn<typeof fetch>()
const changes = () => fetchMock.mock.calls.filter(([path]) => path === '/api/auth/password')

/** Every change gets a CSRF token first, then this answer. */
function answerChange(answer: () => Response | Promise<Response>) {
  fetchMock.mockImplementation(async (path) =>
    path === '/api/auth/csrf'
      ? Response.json({ headerName: 'X-CSRF-TOKEN', token: 't' })
      : answer(),
  )
}
const accepted = () => new Response(null, { status: 204 })

const current = () => screen.getByLabelText('كلمة السر الحالية')
const next = () => screen.getByLabelText('كلمة السر الجديدة')
const confirmation = () => screen.getByLabelText('تأكيد كلمة السر')
const button = () => screen.getByRole('button', { name: 'حفظ كلمة السر' })

async function open() {
  const loader = () => ({ username: 'owner', mustChangePassword: false })
  const router = createMemoryRouter(
    [{ path: '/password', loader, element: <ChangePasswordPage /> }],
    { initialEntries: ['/password?from=%2Fcustomers'] },
  )
  render(<RouterProvider router={router} />)
  await screen.findByRole('heading', { name: 'تغيير كلمة السر' })
}

async function fill(values: [string, string, string]) {
  const fields = [current(), next(), confirmation()]
  for (const [index, value] of values.entries())
    if (value) await userEvent.type(fields[index], value)
  await userEvent.click(button())
}

beforeEach(() => vi.stubGlobal('fetch', fetchMock))
afterEach(() => {
  vi.unstubAllGlobals()
  fetchMock.mockReset()
})

it('sends both passwords once, as typed, then leads to the page', async () => {
  let answer: (response: Response) => void = () => {}
  answerChange(() => new Promise((resolve) => (answer = resolve)))
  await open()
  expect(current()).toHaveFocus()
  await fill([CURRENT, NEW, NEW])
  await userEvent.click(button())
  fireEvent.submit(button().closest('form')!)
  expect(button()).toHaveAttribute('aria-busy', 'true')
  expect(changes()).toHaveLength(1)
  expect(JSON.parse(String(changes()[0][1]?.body))).toEqual({
    currentPassword: CURRENT,
    newPassword: NEW,
  })

  await act(async () => answer(accepted()))
  const message = screen.getByRole('status')
  expect(message).toHaveTextContent('تم تغيير كلمة السر، وانتهت جلساتك على الأجهزة الأخرى')
  expect(message).toHaveFocus()
  expect(screen.queryByLabelText('كلمة السر الحالية')).not.toBeInTheDocument()
  expect(screen.getByRole('link', { name: 'متابعة إلى النظام' })).toHaveAttribute(
    'href',
    '/customers',
  )
})

describe('without a request', () => {
  it.each<[string, [string, string, string], string, string[]]>([
    [
      'empty fields',
      ['', '', ''],
      'كلمة السر الحالية',
      ['أدخل كلمة السر الحالية', 'كلمة السر 10 أحرف على الأقل'],
    ],
    [
      'a short password',
      [CURRENT, '123456789', '123456789'],
      'كلمة السر الجديدة',
      ['كلمة السر 10 أحرف على الأقل'],
    ],
    [
      'the same password',
      [CURRENT, CURRENT, CURRENT],
      'كلمة السر الجديدة',
      ['اختر كلمة سر مختلفة عن الحالية'],
    ],
    [
      'a different confirmation',
      [CURRENT, NEW, 'x'],
      'تأكيد كلمة السر',
      ['كلمتا السر غير متطابقتين'],
    ],
  ])('refuses %s', async (_, values, focused, messages) => {
    await open()
    await fill(values)
    expect(screen.getAllByRole('alert').map((alert) => alert.textContent)).toEqual(messages)
    expect(screen.getByLabelText(focused)).toHaveFocus()
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('forgets the comparison when either side changes', async () => {
    await open()
    await fill([CURRENT, CURRENT, 'x'])
    expect(screen.getAllByRole('alert')).toHaveLength(2)
    await userEvent.type(current(), '1')
    expect(screen.getByRole('alert')).toHaveTextContent('غير متطابقتين')
    await userEvent.type(next(), '2')
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })
})

describe('a refusal by the server', () => {
  const WRONG = 'كلمة السر الحالية غير صحيحة'

  it('shows a wrong password once, under its field, and can be repeated', async () => {
    answerChange(() =>
      Response.json(
        { code: 'WRONG_PASSWORD', detail: WRONG, errors: { currentPassword: WRONG } },
        { status: 422 },
      ),
    )
    await open()
    await fill([CURRENT, NEW, NEW])
    expect(await screen.findByRole('alert')).toHaveTextContent(WRONG)
    expect(current()).toHaveFocus()
    expect(current()).toHaveAccessibleDescription(WRONG)
    expect(next()).toHaveValue(NEW)
    await userEvent.keyboard('{Enter}')
    expect(changes()).toHaveLength(2)
  })

  it('shows that the account is locked, and can be repeated at once', async () => {
    const LOCKED = 'الحساب مقفل مؤقتًا بعد 5 محاولات. حاول بعد 15 دقيقة.'
    answerChange(() => Response.json({ code: 'ACCOUNT_LOCKED', detail: LOCKED }, { status: 422 }))
    await open()
    await fill([CURRENT, NEW, NEW])
    expect(await screen.findByRole('alert')).toHaveTextContent(LOCKED)
    expect(current()).not.toHaveAttribute('aria-invalid')
    expect(button()).toBeEnabled()
    expect(button()).not.toHaveAttribute('aria-disabled')

    answerChange(accepted)
    await userEvent.click(button())
    expect(await screen.findByRole('status')).toHaveTextContent('تم تغيير كلمة السر')
  })

  it('shows a lost connection', async () => {
    fetchMock.mockRejectedValue(new TypeError('Failed to fetch'))
    await open()
    await fill([CURRENT, NEW, NEW])
    expect(await screen.findByRole('alert')).toHaveTextContent('تعذر الاتصال بالنظام')
    expect(button()).not.toHaveAttribute('aria-busy')
  })
})

it('shows and hides the three passwords', async () => {
  await open()
  const show = screen.getByRole('checkbox', { name: 'إظهار كلمة السر' })
  for (const type of ['password', 'text', 'password']) {
    for (const field of [current(), next(), confirmation()])
      expect(field).toHaveAttribute('type', type)
    await userEvent.click(show)
  }
})
