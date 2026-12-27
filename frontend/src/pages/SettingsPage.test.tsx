import { fireEvent, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { SettingsPage } from './SettingsPage.tsx'
import type { BackupList } from '../backups.ts'
import type { BrandNames } from '../brand-names.ts'
import type { Settings } from './use-settings-form.ts'

const defaults: Settings = {
  shopName: 'الجزيرة موبيل',
  shopPhone: null,
  shopAddress: null,
  lateDays: 30,
  backupTime: '23:00',
  backupKeep: 30,
  updatedAt: '2026-12-25T09:30:00.123456Z',
}

const copy = { sizeBytes: 100, error: null }
const good: BackupList = {
  status: { lastSuccessAt: '2026-12-24T20:00:00Z', problem: null, reason: null },
  backups: [
    { ...copy, id: 3, createdAt: '2026-12-24T20:00:00Z', kind: 'AUTO', status: 'DONE' },
    { ...copy, id: 2, createdAt: '2026-12-23T11:30:00Z', kind: 'MANUAL', status: 'DONE' },
    {
      id: 1,
      createdAt: '2026-12-22T20:00:00Z',
      kind: 'AUTO',
      status: 'FAILED',
      sizeBytes: null,
      error: 'القرص ممتلئ',
    },
  ],
}

const noDrive = { state: 'NONE', problem: null, failure: null, code: null, password: null }

const brands: BrandNames[] = [
  { brand: 'Apple', names: 'ابل، ايفون', version: 1, used: true },
  { brand: 'OnePlus', names: '', version: 0, used: true },
  { brand: 'Nokia', names: 'نوكيا', version: 3, used: false },
]

const fetchMock = vi.fn<typeof fetch>()
let getAnswer: () => Response | Promise<Response>
let putAnswer: () => Response | Promise<Response>
let backupAnswer: (method: string, path: string) => Response | Promise<Response>
let brandsAnswer: (method: string) => Response | Promise<Response>
let sent: unknown[]
let sentBrands: unknown[]

beforeEach(() => {
  sent = []
  sentBrands = []
  brandsAnswer = () => Response.json(brands)
  getAnswer = () => Response.json(defaults)
  backupAnswer = () => Response.json(good)
  putAnswer = () => Response.json({ ...defaults, updatedAt: '2026-12-25T10:00:00Z' })
  vi.stubGlobal('fetch', fetchMock)
  fetchMock.mockImplementation(async (input, init) => {
    if (String(input) === '/api/auth/csrf')
      return Response.json({ headerName: 'X-CSRF-TOKEN', token: 't' })
    if (input === '/api/google-drive') return Response.json(noDrive)
    if (String(input).startsWith('/api/backups'))
      return backupAnswer(init?.method ?? '', String(input))
    if (input === '/api/brand-names') {
      if (init?.method === 'PUT') sentBrands.push(JSON.parse(String(init.body)))
      return brandsAnswer(init?.method ?? '')
    }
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

it('shows the settings of the shop', async () => {
  getAnswer = () =>
    Response.json({ ...defaults, shopPhone: '065000101', shopAddress: 'عمّان', lateDays: 45 })
  await open()
  expect(screen.getByRole('heading', { name: 'بيانات المحل' })).toBeInTheDocument()
  expect(field(NAME)).toHaveValue('الجزيرة موبيل')
  expect(field(PHONE)).toHaveValue('065000101')
  expect(field(ADDRESS)).toHaveValue('عمّان')
  expect(field(DAYS)).toHaveValue('45')
  expect(document.body).toHaveFocus()
})

it('saves clean values, says so, and shows them as saved', async () => {
  await open()
  await type(NAME, ' الجزيرة للموبايل ')
  await type(PHONE, '٠٦ ٥٠٠ ٠١٠١')
  await type(ADDRESS, ' عمّان ')
  await type(DAYS, '٤٥')
  const saved = { shopName: 'الجزيرة للموبايل', shopPhone: '065000101', shopAddress: 'عمّان' }
  putAnswer = () =>
    Response.json({ ...defaults, ...saved, lateDays: 45, updatedAt: '2026-12-25T10:00:00Z' })
  await save()

  const message = await screen.findByText(SAVED)
  expect(message.closest('[tabindex]')).toHaveFocus()
  // The settings of the other card go with them as they are
  expect(sent).toEqual([{ ...defaults, ...saved, lateDays: '45' }])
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

const TIME = 'وقت النسخة اليومية'
const KEEP = 'عدد النسخ المحفوظة'
const backupNow = () => screen.getByRole('button', { name: 'نسخة احتياطية الآن' })
const lines = () =>
  screen
    .getAllByRole('row')
    .slice(1)
    .map((row) => row.textContent)

describe('the settings of the daily backup', () => {
  const saveBackup = () =>
    userEvent.click(screen.getByRole('button', { name: 'حفظ إعدادات النسخ' }))

  it('saves them alone, and leaves what is typed in the other card', async () => {
    await open()
    expect(field(TIME)).toHaveValue('23:00')
    expect(field(KEEP)).toHaveValue('30')
    await type(NAME, 'لم يُحفظ بعد')
    fireEvent.change(field(TIME), { target: { value: '21:30' } })
    await type(KEEP, '٤٥')
    const saved = { ...defaults, backupTime: '21:30', backupKeep: 45, updatedAt: 'later' }
    putAnswer = () => Response.json(saved)
    await saveBackup()

    expect(await screen.findByText(SAVED)).toBeInTheDocument()
    expect(sent).toEqual([{ ...defaults, backupTime: '21:30', backupKeep: '45' }])
    expect(field(NAME)).toHaveValue('لم يُحفظ بعد')
    // The next save of the other card starts from these, and is no conflict
    await save()
    expect(sent[1]).toEqual({ ...saved, shopName: 'لم يُحفظ بعد', lateDays: '30' })
  })

  it('refuses an empty time and a number that is not whole', async () => {
    await open()
    fireEvent.change(field(TIME), { target: { value: '' } })
    await type(KEEP, '0')
    await saveBackup()
    expect(field(TIME)).toHaveAccessibleDescription('اختر وقت النسخة اليومية')
    expect(field(TIME)).toHaveFocus()
    expect(field(KEEP)).toHaveAccessibleDescription('أدخل عدد نسخ صحيحًا أكبر من صفر')
    expect(sent).toEqual([])
  })

  it('offers the current ones when another user saved first', async () => {
    await open()
    putAnswer = () =>
      Response.json({ code: 'SETTINGS_CHANGED', detail: 'تغيّرت الإعدادات' }, { status: 409 })
    await saveBackup()
    getAnswer = () => Response.json({ ...defaults, backupTime: '20:00' })
    await userEvent.click(await screen.findByRole('button', { name: 'عرض الإعدادات الحالية' }))
    expect(await screen.findByLabelText(TIME)).toHaveValue('20:00')
    expect(field(TIME)).toHaveFocus()
  })
})

describe('the backups', () => {
  it('shows each with its kind and state, and downloads only good ones', async () => {
    await open()
    await screen.findByRole('table')
    expect(screen.getByText('24/12/2026، 23:00', { selector: 'strong' })).toBeInTheDocument()
    expect(lines()).toEqual([
      '24/12/2026، 23:00تلقائيةناجحةتنزيل',
      '23/12/2026، 14:30يدويةناجحةتنزيل',
      '22/12/2026، 23:00تلقائيةفشلتالقرص ممتلئ',
    ])
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('shows the first ten until the rest is asked for', async () => {
    const backups = Array.from({ length: 12 }, (_, id) => ({ ...good.backups[0]!, id }))
    backupAnswer = () => Response.json({ ...good, backups })
    await open()
    await screen.findByRole('table')
    expect(lines()).toHaveLength(10)
    await userEvent.click(screen.getByRole('button', { name: 'عرض كل النسخ (12)' }))
    expect(lines()).toHaveLength(12)
  })

  it('makes one now, once for a double click', async () => {
    await open()
    await screen.findByRole('table')
    let answer: (response: Response) => void = () => {}
    const posts = vi.fn(() => new Promise<Response>((resolve) => (answer = resolve)))
    backupAnswer = (method) => (method === 'POST' ? posts() : Response.json(good))
    await userEvent.dblClick(backupNow())
    expect(await screen.findByText(/لا تغلق الصفحة/)).toBeInTheDocument()
    await vi.waitFor(() => expect(posts).toHaveBeenCalled())
    const added = { ...good.backups[1]!, id: 4, createdAt: '2026-12-25T11:30:00Z' }
    answer(
      Response.json({
        status: { ...good.status, lastSuccessAt: added.createdAt },
        backups: [added, ...good.backups],
      }),
    )
    const message = await screen.findByText('اكتملت النسخة الاحتياطية')
    expect(message.closest('[tabindex]')).toHaveFocus()
    expect(posts).toHaveBeenCalledTimes(1)
    expect(lines()[0]).toBe('25/12/2026، 14:30يدويةناجحةتنزيل')
    expect(screen.queryByText(/لا تغلق الصفحة/)).not.toBeInTheDocument()
  })

  it('says why one failed and shows its line', async () => {
    await open()
    await screen.findByRole('table')
    const failed = {
      status: { ...good.status, problem: 'LAST_FAILED', reason: 'القرص ممتلئ' },
      backups: [{ ...good.backups[2]!, id: 5, createdAt: '2026-12-25T11:30:00Z' }],
    }
    backupAnswer = (method) =>
      method === 'POST'
        ? Response.json(
            { code: 'BACKUP_FAILED', detail: 'فشلت النسخة الاحتياطية: القرص ممتلئ.' },
            { status: 500 },
          )
        : Response.json(failed)
    await userEvent.click(backupNow())
    expect(await screen.findByRole('alert')).toHaveTextContent(
      'فشلت النسخة الاحتياطية: القرص ممتلئ.',
    )
    await vi.waitFor(() => expect(lines()).toHaveLength(1))
    expect(screen.getAllByRole('alert')).toHaveLength(1)
    expect(screen.queryByText('اكتملت النسخة الاحتياطية')).not.toBeInTheDocument()
  })

  it('asks before it downloads, and then lets the browser do it', async () => {
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (
      this: HTMLAnchorElement,
    ) {
      expect(this.getAttribute('href')).toBe('/api/backups/2/file')
      expect(this).toHaveAttribute('download')
    })
    await open()
    const button = await screen.findByRole('button', { name: 'تنزيل نسخة 23/12/2026، 14:30' })
    const asked = vi.fn(() => new Response(null))
    backupAnswer = (method, path) => {
      expect([method, path]).toEqual(['HEAD', '/api/backups/2/file'])
      return asked()
    }
    await userEvent.click(button)
    expect(await screen.findByText('بدأ تنزيل نسخة 23/12/2026، 14:30')).toBeInTheDocument()
    expect(asked).toHaveBeenCalledTimes(1)
    expect(click).toHaveBeenCalledTimes(1)
    click.mockRestore()
  })

  it('does not download a damaged file, and loads the list again', async () => {
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click')
    await open()
    const [button] = await screen.findAllByRole('button', { name: /^تنزيل/ })
    const damaged = {
      status: { ...good.status, problem: 'LAST_FAILED', reason: 'ملف النسخة ناقص أو مفقود' },
      backups: [{ ...good.backups[0]!, status: 'DAMAGED', error: 'ملف النسخة ناقص أو مفقود' }],
    }
    backupAnswer = (method) =>
      method === 'HEAD' ? new Response(null, { status: 409 }) : Response.json(damaged)
    await userEvent.click(button!)
    expect(await screen.findByRole('alert')).toHaveTextContent('نزّل نسخة أخرى')
    await vi.waitFor(() =>
      expect(lines()).toEqual(['24/12/2026، 23:00تلقائيةتالفةملف النسخة ناقص أو مفقود']),
    )
    expect(click).not.toHaveBeenCalled()
    click.mockRestore()
  })

  it('shows the problem, and that there is no copy yet', async () => {
    backupAnswer = () =>
      Response.json({
        status: { lastSuccessAt: null, problem: 'TOO_OLD', reason: null },
        backups: [],
      })
    await open()
    expect(await screen.findByRole('alert')).toHaveTextContent('لا توجد نسخة احتياطية ناجحة بعد.')
    expect(screen.getByText('لا توجد نسخ بعد')).toBeInTheDocument()
  })

  it('can try again when the list does not load', async () => {
    backupAnswer = () => Promise.reject(new TypeError('Failed to fetch'))
    await open()
    expect(await screen.findByRole('alert')).toHaveTextContent('تعذر الاتصال بالنظام')
    backupAnswer = () => Response.json(good)
    await userEvent.click(screen.getByRole('button', { name: 'إعادة المحاولة' }))
    expect(await screen.findByRole('table')).toBeInTheDocument()
  })
})

describe('the names of the brands', () => {
  const SAVED_BRANDS = 'حُفظت أسماء الشركات'
  const saveBrands = () =>
    userEvent.click(screen.getByRole('button', { name: 'حفظ أسماء الشركات' }))
  async function openBrands() {
    await open()
    await screen.findByLabelText('OnePlus')
  }

  it('shows every brand, a new one with an empty field, and one without products', async () => {
    await openBrands()
    expect(field('Apple')).toHaveValue('ابل، ايفون')
    expect(field('OnePlus')).toHaveValue('')
    expect(field('OnePlus')).not.toHaveAccessibleDescription()
    expect(field('Nokia')).toHaveValue('نوكيا')
    expect(field('Nokia')).toHaveAccessibleDescription(/لا توجد سلع بهذه الشركة الآن/)
  })

  it('sends only the changed ones, and shows them as saved', async () => {
    await openBrands()
    await type(NAME, 'لم يُحفظ بعد')
    await type('OnePlus', ' ون بلس ,')
    await type('Nokia', '')
    brandsAnswer = () =>
      Response.json([brands[0], { ...brands[1], names: 'ون بلس', version: 1 }] as BrandNames[])
    await saveBrands()
    expect((await screen.findByText(SAVED_BRANDS)).closest('[tabindex]')).toHaveFocus()
    expect(sentBrands).toEqual([
      {
        brands: [
          { brand: 'OnePlus', names: ' ون بلس ,', version: 0 },
          { brand: 'Nokia', names: '', version: 3 },
        ],
      },
    ])
    expect(field('OnePlus')).toHaveValue('ون بلس')
    expect(screen.queryByLabelText('Nokia')).not.toBeInTheDocument()
    expect(field(NAME)).toHaveValue('لم يُحفظ بعد')
    expect(sent).toEqual([])

    await type('OnePlus', 'وان')
    expect(screen.queryByText(SAVED_BRANDS)).not.toBeInTheDocument()
    await saveBrands()
    await screen.findByText(SAVED_BRANDS)
    expect(sentBrands[1]).toEqual({ brands: [{ brand: 'OnePlus', names: 'وان', version: 1 }] })
  })

  it('shows a mistake under its field without sending', async () => {
    await openBrands()
    await type('Apple', '1،2،3،4،5،6،7،8،9،10،11')
    await type('OnePlus', 'م'.repeat(51))
    await saveBrands()
    expect(field('Apple')).toHaveAccessibleDescription('10 أسماء على الأكثر لكل شركة')
    expect(field('Apple')).toHaveFocus()
    expect(field('OnePlus')).toHaveAccessibleDescription(/كل اسم 50 حرفًا على الأكثر/)
    expect(sentBrands).toEqual([])
  })

  it('shows a refusal of the server under the brand it is about', async () => {
    await openBrands()
    await type('Nokia', 'نوكيا الجديدة')
    brandsAnswer = () =>
      Response.json(
        { code: 'VALIDATION_FAILED', detail: 'راجع', errors: { 'brands[0].names': 'من الخادم' } },
        { status: 422 },
      )
    await saveBrands()
    expect(await screen.findByText('من الخادم')).toBeInTheDocument()
    expect(field('Nokia')).toHaveFocus()
    expect(field('Apple')).not.toHaveAttribute('aria-invalid')
  })

  it('offers the current names when another admin saved first', async () => {
    await openBrands()
    await type('Apple', 'تفاحة')
    brandsAnswer = () =>
      Response.json({ code: 'BRAND_NAMES_CHANGED', detail: 'تغيّرت الأسماء' }, { status: 409 })
    await saveBrands()
    expect(await screen.findByRole('alert')).toHaveTextContent('تغيّرت الأسماء')
    expect(field('Apple')).toHaveValue('تفاحة')
    brandsAnswer = () => Response.json([{ ...brands[0], names: 'أبل', version: 2 }])
    await userEvent.click(screen.getByRole('button', { name: 'عرض الأسماء الحالية' }))
    expect(await screen.findByLabelText('Apple')).toHaveValue('أبل')
    expect(field('Apple')).toHaveFocus()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('sends once for a double click, and keeps what is typed meanwhile', async () => {
    await openBrands()
    await type('Apple', 'تفاحة')
    let answer: (response: Response) => void = () => {}
    brandsAnswer = () => new Promise((resolve) => (answer = resolve))
    await userEvent.dblClick(screen.getByRole('button', { name: 'حفظ أسماء الشركات' }))
    await vi.waitFor(() => expect(sentBrands).toHaveLength(1))
    await type('OnePlus', 'وان')
    answer(Response.json([{ ...brands[0], names: 'تفاحة', version: 2 }, brands[1]]))
    await screen.findByText(SAVED_BRANDS)
    expect(sentBrands).toHaveLength(1)
    expect(field('OnePlus')).toHaveValue('وان')
  })

  it('can try again when they do not load, and says when there are none', async () => {
    brandsAnswer = () => Promise.reject(new TypeError('Failed to fetch'))
    await open()
    expect(await screen.findByRole('alert')).toHaveTextContent('تعذر الاتصال بالنظام')
    brandsAnswer = () => Response.json([])
    await userEvent.click(screen.getByRole('button', { name: 'إعادة المحاولة' }))
    expect(await screen.findByText(/لا توجد شركات بعد/)).toBeInTheDocument()
  })
})
