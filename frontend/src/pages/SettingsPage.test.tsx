import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { SettingsPage } from './SettingsPage.tsx'
import type { Settings } from './ShopForm.tsx'

const defaults: Settings = {
  shopName: 'الجزيرة موبيل',
  shopPhone: null,
  shopAddress: null,
  lateDays: 30,
  updatedAt: '2026-12-25T09:30:00.123456Z',
}

const fetchMock = vi.fn<typeof fetch>()
let getAnswer: () => Response | Promise<Response>
let putAnswer: () => Response | Promise<Response>
let sent: unknown[]

beforeEach(() => {
  sent = []
  getAnswer = () => Response.json(defaults)
  putAnswer = () => Response.json({ ...defaults, updatedAt: '2026-12-25T10:00:00Z' })
  vi.stubGlobal('fetch', fetchMock)
  fetchMock.mockImplementation(async (input, init) => {
    if (String(input) === '/api/auth/csrf')
      return Response.json({ headerName: 'X-CSRF-TOKEN', token: 't' })
    expect(input).toBe('/api/settings')
    if (init?.method === 'GET') return getAnswer()
    sent.push(JSON.parse(String(init?.body)))
    return putAnswer()
  })
})
afterEach(() => {
  vi.unstubAllGlobals()
  fetchMock.mockReset()
})

const NAME = 'اسم المحل'
const PHONE = 'هاتف المحل'
const ADDRESS = 'العنوان'
const DAYS = 'يظهر الزبون متأخرًا إذا مر عليه دون دفع (يوم)'
const SAVED = 'حُفظت الإعدادات'
const field = (label: string) => screen.getByLabelText(label)
const save = () => userEvent.click(screen.getByRole('button', { name: 'حفظ الإعدادات' }))

async function open() {
  render(<SettingsPage title="الإعدادات" />)
  await screen.findByLabelText(NAME)
}
async function type(label: string, text: string) {
  await userEvent.clear(field(label))
  if (text) await userEvent.type(field(label), text)
}

it('shows the settings, and nothing about the backup before S-37', async () => {
  getAnswer = () =>
    Response.json({ ...defaults, shopPhone: '065000101', shopAddress: 'عمّان', lateDays: 45 })
  await open()
  expect(screen.getByRole('heading', { name: 'بيانات المحل' })).toBeInTheDocument()
  expect(field(NAME)).toHaveValue('الجزيرة موبيل')
  expect(field(PHONE)).toHaveValue('065000101')
  expect(field(ADDRESS)).toHaveValue('عمّان')
  expect(field(DAYS)).toHaveValue('45')
  expect(document.body).toHaveFocus()
  expect(screen.getAllByRole('button')).toHaveLength(1)
  expect(screen.queryByText(/نسخ/)).not.toBeInTheDocument()
})

it('saves clean values, says so, and shows them as saved', async () => {
  await open()
  await type(NAME, ' الجزيرة للموبايل ')
  await type(PHONE, '٠٦ ٥٠٠ ٠١٠١')
  await type(ADDRESS, ' عمّان ')
  await type(DAYS, '٤٥')
  const saved = { shopName: 'الجزيرة للموبايل', shopPhone: '065000101', shopAddress: 'عمّان' }
  putAnswer = () => Response.json({ ...saved, lateDays: 45, updatedAt: '2026-12-25T10:00:00Z' })
  await save()

  const message = await screen.findByText(SAVED)
  expect(message.closest('[tabindex]')).toHaveFocus()
  expect(sent).toEqual([{ ...saved, lateDays: '45', updatedAt: defaults.updatedAt }])
  expect(field(NAME)).toHaveValue('الجزيرة للموبايل')
  expect(field(PHONE)).toHaveValue('065000101')
})

it('hides the message with the next edit, and saves again with the new time', async () => {
  await open()
  await save()
  await screen.findByText(SAVED)
  await type(DAYS, '60')
  expect(screen.queryByText(SAVED)).not.toBeInTheDocument()
  await save()
  await screen.findByText(SAVED)
  expect(sent).toEqual([
    { ...defaults, lateDays: '30' },
    { ...defaults, lateDays: '60', updatedAt: '2026-12-25T10:00:00Z' },
  ])
})

it('shows every mistake under its field without sending', async () => {
  await open()
  await type(NAME, ' ')
  await type(PHONE, '123')
  await type(ADDRESS, '')
  await userEvent.click(field(ADDRESS))
  await userEvent.paste('ع'.repeat(201))
  await type(DAYS, '0')
  await save()
  expect(field(NAME)).toHaveAccessibleDescription('اكتب اسم المحل')
  expect(field(NAME)).toHaveFocus()
  expect(field(PHONE)).toHaveAccessibleDescription('أدخل رقم هاتف صحيح')
  expect(field(ADDRESS)).toHaveAccessibleDescription('العنوان 200 حرف على الأكثر')
  expect(field(DAYS)).toHaveAccessibleDescription('أدخل عدد أيام صحيحًا أكبر من صفر')
  expect(sent).toEqual([])

  await type(NAME, 'الجزيرة')
  expect(field(NAME)).not.toHaveAttribute('aria-invalid')
})

it('shows a refusal of the server under its field', async () => {
  await open()
  putAnswer = () =>
    Response.json(
      { code: 'VALIDATION_FAILED', detail: 'راجع الحقول', errors: { lateDays: 'من الخادم' } },
      { status: 422 },
    )
  await save()
  expect(await screen.findByText('من الخادم')).toBeInTheDocument()
  expect(field(DAYS)).toHaveFocus()
  expect(screen.queryByText('راجع الحقول')).not.toBeInTheDocument()
})

it('keeps what was typed when the system does not answer', async () => {
  await open()
  await type(DAYS, '45')
  putAnswer = () => Promise.reject(new TypeError('Failed to fetch'))
  await save()
  expect(await screen.findByRole('alert')).toHaveTextContent('تعذر الاتصال بالنظام')
  expect(field(DAYS)).toHaveValue('45')
})

it('offers the current settings when another user saved first', async () => {
  await open()
  await type(PHONE, '0790000103')
  putAnswer = () =>
    Response.json({ code: 'SETTINGS_CHANGED', detail: 'تغيّرت الإعدادات' }, { status: 409 })
  await save()
  expect(await screen.findByRole('alert')).toHaveTextContent('تغيّرت الإعدادات')
  // To copy it before it goes
  expect(field(PHONE)).toHaveValue('0790000103')

  const current = { ...defaults, lateDays: 45, updatedAt: '2026-12-25T11:00:00Z' }
  getAnswer = () => Response.json(current)
  await userEvent.click(screen.getByRole('button', { name: 'عرض الإعدادات الحالية' }))
  expect(await screen.findByLabelText(DAYS)).toHaveValue('45')
  expect(field(PHONE)).toHaveValue('')
  expect(field(NAME)).toHaveFocus()
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()

  putAnswer = () => Response.json(current)
  await save()
  await screen.findByText(SAVED)
  expect(sent[1]).toEqual({ ...current, lateDays: '45' })
})

it('sends once for a double click', async () => {
  await open()
  let answer: (response: Response) => void = () => {}
  putAnswer = () => new Promise((resolve) => (answer = resolve))
  await userEvent.dblClick(screen.getByRole('button', { name: 'حفظ الإعدادات' }))
  await vi.waitFor(() => expect(sent).toHaveLength(1))
  answer(Response.json(defaults))
  await screen.findByText(SAVED)
  expect(sent).toHaveLength(1)
})

it('can try again when the settings do not load', async () => {
  getAnswer = () => Promise.reject(new TypeError('Failed to fetch'))
  render(<SettingsPage title="الإعدادات" />)
  expect(await screen.findByRole('alert')).toHaveTextContent('تعذر الاتصال بالنظام')
  getAnswer = () => Response.json(defaults)
  await userEvent.click(screen.getByRole('button', { name: 'إعادة المحاولة' }))
  expect(await screen.findByLabelText(NAME)).toHaveValue('الجزيرة موبيل')
})
