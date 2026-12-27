import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { GoogleDriveCard, type GoogleDrive } from './GoogleDriveCard.tsx'

const none: GoogleDrive = {
  state: 'NONE',
  account: null,
  connectedAt: null,
  uploadedAt: null,
  uploadedBackupAt: null,
  uploading: false,
  problem: null,
  failure: null,
  code: null,
  password: null,
}
const code: GoogleDrive = {
  ...none,
  state: 'CODE',
  code: {
    userCode: 'GQVQ-JKEC',
    address: 'https://www.google.com/device',
    expiresAt: '2026-12-26T21:00:00Z',
  },
}
const password: GoogleDrive = { ...none, state: 'PASSWORD', password: 'k7mw-p3xd-9hta-re4n-x2fb' }
const connected: GoogleDrive = {
  ...none,
  state: 'CONNECTED',
  account: 'shop@example.com',
  connectedAt: '2026-12-26T20:00:00Z',
  uploadedAt: '2026-12-26T20:01:00Z',
}

const fetchMock = vi.fn<typeof fetch>()
const onDone = vi.fn<(message: string) => void>()
let shown: GoogleDrive
let answer: () => Response | Promise<Response>
let sent: [string, unknown][]

beforeEach(() => {
  sent = []
  shown = none
  vi.stubGlobal('fetch', fetchMock)
  fetchMock.mockImplementation(async (input, init) => {
    if (String(input) === '/api/auth/csrf')
      return Response.json({ headerName: 'X-CSRF-TOKEN', token: 't' })
    if (init?.method === 'GET') return Response.json(shown)
    sent.push([
      `${init?.method} ${String(input).replace('/api/google-drive', '')}`,
      init?.body ? JSON.parse(String(init.body)) : undefined,
    ])
    return answer()
  })
})
afterEach(() => {
  vi.unstubAllGlobals()
  fetchMock.mockReset()
  onDone.mockReset()
})

const button = (name: string) => screen.getByRole('button', { name })
const click = (name: string) => userEvent.click(button(name))
const refuse = (status: number, body: object) => () => Response.json(body, { status })

async function open(drive: GoogleDrive, first: string) {
  shown = drive
  render(<GoogleDriveCard onDone={onDone} />)
  await screen.findByRole('button', { name: first })
}

it('connects with a code, and completes only after the password is saved', async () => {
  await open(none, 'ربط مع Google Drive')
  await userEvent.type(screen.getByLabelText('Client ID'), 'id')
  await userEvent.type(screen.getByLabelText('Client secret'), 'secret')
  expect(screen.getByLabelText('Client secret')).toHaveAttribute('type', 'password')
  answer = () => Response.json(code)
  await click('ربط مع Google Drive')
  expect(await screen.findByText('GQVQ-JKEC')).toBeInTheDocument()
  expect(screen.getByRole('link', { name: 'www.google.com/device' })).toHaveAttribute(
    'href',
    'https://www.google.com/device',
  )
  expect(sent).toEqual([['POST /connection', { clientId: 'id', clientSecret: 'secret' }]])

  await click('وافقت في صفحة Google')
  expect(await screen.findByRole('alert')).toHaveTextContent('لم تصل موافقتك بعد')
  answer = () => Response.json(password)
  await click('وافقت في صفحة Google')
  expect(await screen.findByText('k7mw-p3xd-9hta-re4n-x2fb')).toBeInTheDocument()
  expect(button('إكمال الربط')).toBeDisabled()
  await userEvent.click(screen.getByRole('checkbox'))
  answer = () => Response.json(connected)
  await click('إكمال الربط')
  await vi.waitFor(() => expect(onDone).toHaveBeenLastCalledWith('تم الربط مع Google Drive'))
  expect(sent.at(-1)?.[0]).toBe('POST /connection/confirm')
  expect(screen.getByText('shop@example.com')).toBeInTheDocument()
  expect(screen.queryByText(/k7mw/)).not.toBeInTheDocument()
})

it('starts again when the page was loaded again before the password was saved', async () => {
  await open({ ...password, password: null }, 'البدء من جديد')
  answer = () => Response.json(none)
  await click('البدء من جديد')
  expect(await screen.findByLabelText('Client ID')).toBeInTheDocument()
  expect(sent).toEqual([['DELETE /connection', undefined]])
})

it('keeps the password on the page when completing fails', async () => {
  await open(code, 'وافقت في صفحة Google')
  answer = () => Response.json(password)
  await click('وافقت في صفحة Google')
  await screen.findByText(password.password!)
  await userEvent.click(screen.getByRole('checkbox'))
  shown = { ...password, password: null }
  answer = refuse(500, { code: 'GOOGLE_NOT_SAVED', detail: 'تعذر حفظ الربط' })
  await click('إكمال الربط')
  expect(await screen.findByText('تعذر حفظ الربط')).toBeInTheDocument()
  expect(screen.getByText(password.password!)).toBeInTheDocument()
})

it('shows a mistake under its field, and keeps what was typed', async () => {
  await open(none, 'ربط مع Google Drive')
  await userEvent.type(screen.getByLabelText('Client ID'), 'id')
  answer = refuse(422, { code: 'VALIDATION_FAILED', detail: 'راجع', errors: { clientId: 'خطأ' } })
  await click('ربط مع Google Drive')
  await vi.waitFor(() =>
    expect(screen.getByLabelText('Client ID')).toHaveAccessibleDescription('خطأ'),
  )
  expect(screen.getByLabelText('Client ID')).toHaveValue('id')
})

it('uploads once for a double click, and says how it ended', async () => {
  await open(connected, 'ارفع الآن')
  let finish: (response: Response) => void = () => {}
  answer = () => new Promise((resolve) => (finish = resolve))
  await userEvent.dblClick(button('ارفع الآن'))
  await vi.waitFor(() => expect(sent).toHaveLength(1))
  finish(Response.json(connected))
  await vi.waitFor(() =>
    expect(onDone).toHaveBeenLastCalledWith('أحدث نسخة موجودة في Google Drive'),
  )
  expect(sent).toHaveLength(1)
  onDone.mockReset()
  answer = () => Response.json({ ...connected, failure: 'تعذر الاتصال بـ Google' })
  await click('ارفع الآن')
  expect(await screen.findByText(/لم ينجح آخر رفع: تعذر الاتصال/)).toBeInTheDocument()
  expect(onDone).not.toHaveBeenCalledWith('أحدث نسخة موجودة في Google Drive')
})

it('disconnects only after a question', async () => {
  await open(connected, 'فصل')
  await click('فصل')
  expect(screen.getByRole('dialog')).toHaveTextContent('الملفات التي في حسابك تبقى')
  await click('رجوع')
  expect(sent).toEqual([])
  await click('فصل')
  answer = () => Response.json(none)
  await userEvent.click(screen.getAllByRole('button', { name: 'فصل' }).at(-1)!)
  await vi.waitFor(() => expect(onDone).toHaveBeenLastCalledWith('تم فصل Google Drive'))
  expect(sent).toEqual([['DELETE /connection', undefined]])
})

it('connects again with the saved client, and asks for another when Google refuses it', async () => {
  await open({ ...connected, problem: 'DRIVE_ENDED' }, 'ربط من جديد')
  expect(screen.getByRole('alert')).toHaveTextContent('انتهى الربط مع Google Drive')
  answer = refuse(409, { code: 'GOOGLE_CLIENT_REFUSED', detail: 'لم تقبل Google' })
  await click('ربط من جديد')
  expect(await screen.findByLabelText('Client ID')).toBeInTheDocument()
  expect(screen.getByText('لم تقبل Google')).toBeInTheDocument()
  expect(sent).toEqual([['POST /connection', {}]])
  await click('رجوع')
  expect(button('ربط من جديد')).toBeInTheDocument()
})
