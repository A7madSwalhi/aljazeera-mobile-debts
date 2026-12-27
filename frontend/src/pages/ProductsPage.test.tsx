import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { APP_ROUTE, type CurrentUser } from '../session.ts'
import type { Category } from './CategoryForm.tsx'
import type { Product } from './ProductForm.tsx'
import { ProductsPage } from './ProductsPage.tsx'

const phone: Product = {
  id: 1,
  name: 'Apple iPhone 17 256GB',
  categoryId: 1,
  categoryName: 'أجهزة خلوية',
  brand: 'Apple',
  barcode: null,
  faceValue: null,
  defaultPrice: '889.000',
  active: true,
  image: 'one.jpg',
  updatedAt: '2026-12-27T08:00:00.123456Z',
}
const card: Product = {
  id: 7,
  name: 'زين ميكس 3.25+3.25',
  categoryId: 2,
  categoryName: 'ألعاب',
  brand: 'Zain',
  barcode: '6251',
  faceValue: '6.500',
  defaultPrice: '8.520',
  active: false,
  image: null,
  updatedAt: '2026-12-26T08:00:00Z',
}
const admin: CurrentUser = {
  id: 1,
  username: 'owner',
  fullName: 'صاحب المحل',
  role: 'ADMIN',
  mustChangePassword: false,
  permissions: [],
}

/** jsdom shows no pictures, so it has no addresses for them. */
class PreviewUrl extends URL {
  static open: string[] = []
  static override createObjectURL(file: File) {
    this.open.push(`blob:${file.name}`)
    return `blob:${file.name}`
  }
  static override revokeObjectURL(address: string) {
    this.open = this.open.filter((one) => one !== address)
  }
}

const fetchMock = vi.fn<typeof fetch>()
/** The answer to a change, and what was sent. */
let changeAnswer: (path: string) => Response | Promise<Response>
let sent: { method?: string; path: string; body: unknown }[]
/** The parameters of every list that was asked for. */
let asked: string[]
let total: number
let categories: Category[]
const scrollIntoView = vi.fn()
const SAVED_AT = '2026-12-27T10:00:00Z'
/** As the server: the number and the moment after a save, and nothing after another change. */
function savedAnswer(path: string) {
  if (path === '/api/products')
    return Response.json({ id: 251, updatedAt: SAVED_AT }, { status: 201 })
  const [, id] = /^\/api\/products\/(\d+)$/.exec(path) ?? []
  return id
    ? Response.json({ id: Number(id), updatedAt: SAVED_AT })
    : new Response(null, { status: 204 })
}

beforeEach(() => {
  sent = []
  asked = []
  total = 2
  // The name of a category says nothing about its cards
  categories = [
    { id: 1, name: 'أجهزة خلوية', card: false, productCount: 1, updatedAt: '2026-12-27T08:00:00Z' },
    { id: 2, name: 'ألعاب', card: true, productCount: 1, updatedAt: '2026-12-27T08:00:00Z' },
    {
      id: 3,
      name: 'بطاقات ذاكرة',
      card: false,
      productCount: 0,
      updatedAt: '2026-12-27T08:00:00Z',
    },
  ]
  changeAnswer = savedAnswer
  vi.stubGlobal('URL', PreviewUrl)
  Element.prototype.scrollIntoView = scrollIntoView
  vi.stubGlobal('fetch', fetchMock)
  fetchMock.mockImplementation(async (input, init) => {
    const url = new URL(String(input), 'http://shop')
    if (url.pathname === '/api/auth/csrf')
      return Response.json({ headerName: 'X-CSRF-TOKEN', token: 't' })
    if (url.pathname === '/api/categories') return Response.json(categories)
    if (init?.method === 'GET') {
      const { q, categoryId, brand, active, page } = Object.fromEntries(url.searchParams)
      asked.push([q, categoryId, brand, active, page].join('|'))
      const items = [phone, card].filter((product) => product.name.includes(q))
      const all = Math.min(total, items.length * 100)
      return Response.json({
        items: Number(page) * 20 < all ? items : [],
        page: Number(page),
        size: 20,
        total: all,
        brands: ['Apple', 'Zain'],
      })
    }
    const body = init?.body
    sent.push({
      method: init?.method,
      path: url.pathname,
      body: typeof body === 'string' ? JSON.parse(body) : body,
    })
    return changeAnswer(url.pathname)
  })
})
afterEach(() => {
  vi.unstubAllGlobals()
  fetchMock.mockReset()
  scrollIntoView.mockReset()
})

function show(user: CurrentUser = admin) {
  const router = createMemoryRouter([
    { id: APP_ROUTE, path: '/', loader: () => user, element: <ProductsPage title="السلع" /> },
  ])
  render(<RouterProvider router={router} />)
}
async function open(user?: CurrentUser) {
  show(user)
  await screen.findByRole('row', { name: /Apple/ })
}

const button = (name: string) => screen.getByRole('button', { name })
const click = (name: string) => userEvent.click(button(name))
const field = (label: string) => screen.getByLabelText(label)
const choose = (label: string, option: string) => userEvent.selectOptions(field(label), option)
const save = () => click('حفظ السلعة')
const FACE = 'قيمة الرصيد (د.أ)'
async function edit(name: string) {
  await click(`تعديل ${name}`)
  await screen.findByRole('heading', { name: 'تعديل السلعة' })
}
async function fillNew() {
  await click('إضافة سلعة')
  await screen.findByRole('heading', { name: 'سلعة جديدة' })
  await userEvent.type(field('اسم السلعة'), ' شاحن سريع ')
  await choose('التصنيف', 'أجهزة خلوية')
  await userEvent.type(field('سعر البيع (د.أ)'), '٩٫٥')
}

it('lists the products with their price, credit and status', async () => {
  await open()
  const cells = (name: RegExp) =>
    within(screen.getByRole('row', { name }))
      .getAllByRole('cell')
      .slice(0, 3)
      .map((cell) => cell.textContent)
  expect(cells(/Apple/)).toEqual(['أجهزة خلوية', '889.000', 'متاحة'])
  expect(cells(/زين/)).toEqual(['ألعاب', '8.520رصيد 6.500', 'موقوفة'])
  expect(screen.getByText('عدد النتائج: 2')).toBeInTheDocument()
  expect(screen.queryByRole('navigation', { name: 'الصفحات' })).not.toBeInTheDocument()
})

it('says that the first prices are estimates', async () => {
  await open({ ...admin, role: 'VIEWER' })
  expect(screen.getByText(/أسعار السلع المضافة مسبقًا مع النظام تقديرية/)).toBeInTheDocument()
})

it('searches once after the typing stops, and together with the filters', async () => {
  await open()
  await userEvent.type(field('بحث في السلع'), 'زين')
  await waitFor(() => expect(screen.queryByRole('row', { name: /Apple/ })).not.toBeInTheDocument())
  await choose('فلترة حسب التصنيف', 'ألعاب')
  await choose('فلترة حسب الشركة', 'Zain')
  await choose('فلترة حسب الحالة', 'موقوفة')
  await waitFor(() =>
    expect(asked).toEqual([
      '||||0',
      'زين||||0',
      'زين|2|||0',
      'زين|2|Zain||0',
      'زين|2|Zain|false|0',
    ]),
  )
  await userEvent.type(field('بحث في السلع'), ' لا')
  expect(await screen.findByText('لا توجد سلعة مطابقة.')).toBeInTheDocument()
})

it('does not send the typed text twice when a filter follows at once', async () => {
  await open()
  await userEvent.type(field('بحث في السلع'), 'زين')
  await choose('فلترة حسب الحالة', 'موقوفة')
  await new Promise((resolve) => setTimeout(resolve, 400))
  expect(asked).toEqual(['||||0', 'زين|||false|0'])
})

it('opens the next page of the same filters, and new filters from the first page', async () => {
  total = 45
  await open()
  await choose('فلترة حسب الحالة', 'متاحة')
  await waitFor(() => expect(asked).toHaveLength(2))
  await click('التالي')
  expect(await screen.findByText('من 21 إلى 40، المجموع 45')).toBeInTheDocument()
  expect(scrollIntoView).toHaveBeenCalledOnce()
  await choose('فلترة حسب الحالة', 'كل الحالات')
  await screen.findByText('من 1 إلى 20، المجموع 45')
  expect(asked).toEqual(['||||0', '|||true|0', '|||true|1', '||||0'])
})

it('goes to the last page when the open one became empty', async () => {
  total = 41
  await open()
  await click('التالي')
  await screen.findByText('من 21 إلى 40، المجموع 41')
  total = 20
  await click('التالي')
  await waitFor(() => expect(asked).toEqual(['||||0', '||||1', '||||2', '||||0']))
  expect(await screen.findByRole('row', { name: /Apple/ })).toBeInTheDocument()
})

it('adds a product, then says so and shows the whole list again', async () => {
  await open()
  await choose('فلترة حسب الحالة', 'متاحة')
  await fillNew()
  expect(field('سعر البيع (د.أ)')).toHaveValue('9.5')
  await userEvent.type(field('الشركة (اختياري)'), 'Anker')
  await userEvent.type(field('الباركود (اختياري)'), '٦٢٥١ ٠٠١')
  await save()

  const message = await screen.findByText('أُضيفت شاحن سريع')
  expect(message.closest('[tabindex]')).toHaveFocus()
  expect(sent).toEqual([
    {
      method: 'POST',
      path: '/api/products',
      body: {
        name: 'شاحن سريع',
        categoryId: 1,
        brand: 'Anker',
        barcode: '6251001',
        faceValue: null,
        defaultPrice: '9.5',
      },
    },
  ])
  await waitFor(() => expect(asked.at(-1)).toBe('||||0'))
  expect(field('فلترة حسب الحالة')).toHaveValue('')
  expect(screen.queryByRole('heading', { name: 'سلعة جديدة' })).not.toBeInTheDocument()
})

it('edits a price and stays at the same place of the list', async () => {
  total = 45
  await open()
  await choose('فلترة حسب الشركة', 'Zain')
  await click('التالي')
  await screen.findByText('من 21 إلى 40، المجموع 45')
  await edit(card.name)
  expect(field('اسم السلعة')).toHaveFocus()
  expect(field(FACE)).toHaveValue('6.500')
  expect(screen.getByText('تغيير السعر لا يؤثر على الفواتير السابقة.')).toBeInTheDocument()
  await userEvent.clear(field('سعر البيع (د.أ)'))
  await userEvent.type(field('سعر البيع (د.أ)'), '9')
  await save()
  expect(await screen.findByText(`حُفظ تعديل ${card.name}`)).toBeInTheDocument()
  expect(sent).toEqual([
    {
      method: 'PUT',
      path: '/api/products/7',
      body: {
        name: card.name,
        categoryId: 2,
        brand: 'Zain',
        barcode: '6251',
        faceValue: '6.500',
        defaultPrice: '9',
        updatedAt: card.updatedAt,
      },
    },
  ])
  await waitFor(() => expect(asked.slice(-2)).toEqual(['||Zain||1', '||Zain||1']))
})

it('keeps a refused price, shows what is saved now, and then saves on purpose', async () => {
  const CHANGED = 'عدّل مستخدم آخر هذه السلعة بعد أن فتحتها، ولم يُحفظ تعديلك.'
  const current = { ...card, defaultPrice: '8.750', barcode: null, updatedAt: SAVED_AT }
  changeAnswer = (path) =>
    (sent.at(-1)!.body as Product).updatedAt === SAVED_AT
      ? savedAnswer(path)
      : Response.json(
          { code: 'PRODUCT_CHANGED', detail: CHANGED, data: { current } },
          { status: 409 },
        )
  await open()
  await edit(card.name)
  await userEvent.clear(field('سعر البيع (د.أ)'))
  await userEvent.type(field('سعر البيع (د.أ)'), '٩')
  await save()
  const message = await screen.findByText(CHANGED)
  expect(message.closest('[tabindex]')).toHaveFocus()
  expect(field('سعر البيع (د.أ)')).toHaveValue('9')
  const lines = within(message.closest('[role=alert]')!).getAllByRole('listitem')
  expect(lines.map((line) => line.textContent)).toEqual([
    'سعر البيع: المحفوظ الآن 8.750، وفي نموذجك 9.000',
    'الباركود: المحفوظ الآن فارغ، وفي نموذجك 6251',
  ])
  fireEvent.click(button('حفظ ما في النموذج'), { detail: 2 })
  await act(async () => {})
  expect(sent).toHaveLength(1)

  await click('حفظ ما في النموذج')
  expect(await screen.findByText(`حُفظ تعديل ${card.name}`)).toBeInTheDocument()
  expect(sent[1].body).toMatchObject({ defaultPrice: '9', updatedAt: SAVED_AT })
})

it('takes the saved price instead of the typed one', async () => {
  const current = { ...card, defaultPrice: '8.750', updatedAt: SAVED_AT }
  changeAnswer = () =>
    Response.json({ code: 'PRODUCT_CHANGED', detail: 'تغيّرت', data: { current } }, { status: 409 })
  await open()
  await edit(card.name)
  await userEvent.clear(field('سعر البيع (د.أ)'))
  await userEvent.type(field('سعر البيع (د.أ)'), '1')
  await save()
  await screen.findByText('تغيّرت')
  await click('أخذ البيانات المحفوظة')
  expect(field('سعر البيع (د.أ)')).toHaveValue('8.750')
})

// TC-36: by the option of the category, whatever its name
it('asks for the credit only in a card category', async () => {
  await open()
  await fillNew()
  await choose('التصنيف', 'بطاقات ذاكرة')
  expect(screen.queryByLabelText(FACE)).not.toBeInTheDocument()
  await choose('التصنيف', 'ألعاب')
  await save()
  expect(field(FACE)).toHaveFocus()
  expect(field(FACE)).toHaveAccessibleDescription(
    'أدخل قيمة رصيد أكبر من صفر، بثلاث منازل عشرية كحد أقصى',
  )
  expect(sent).toEqual([])
  await userEvent.type(field(FACE), '٦٫٥')
  await save()
  await waitFor(() => expect(sent).toHaveLength(1))
  expect(sent[0].body).toMatchObject({ categoryId: 2, faceValue: '6.5', defaultPrice: '9.5' })
})

it('warns that a card loses its credit in another category', async () => {
  await open()
  await edit(card.name)
  await choose('التصنيف', 'أجهزة خلوية')
  expect(field('التصنيف')).toHaveAccessibleDescription(/تُحذف قيمة الرصيد/)
  await save()
  await waitFor(() => expect(sent).toHaveLength(1))
  expect(sent[0].body).toMatchObject({ categoryId: 1, faceValue: null })
})

it('shows all the mistakes before sending', async () => {
  await open()
  await click('إضافة سلعة')
  await screen.findByRole('heading', { name: 'سلعة جديدة' })
  await save()
  expect(field('اسم السلعة')).toHaveFocus()
  expect(field('اسم السلعة')).toHaveAccessibleDescription('اكتب اسم السلعة')
  expect(field('التصنيف')).toHaveAccessibleDescription('اختر التصنيف')
  expect(field('سعر البيع (د.أ)')).toHaveAccessibleDescription(/أدخل سعرًا أكبر من صفر/)
  expect(sent).toEqual([])
})

it('shows a taken barcode under its field and keeps the form', async () => {
  const taken = 'هذا الباركود مستخدم لسلعة أخرى'
  changeAnswer = () =>
    Response.json(
      { code: 'BARCODE_TAKEN', detail: taken, errors: { barcode: taken } },
      { status: 409 },
    )
  await open()
  await edit(card.name)
  await save()
  expect(await screen.findByRole('alert')).toHaveTextContent(taken)
  expect(field('الباركود (اختياري)')).toHaveFocus()
  expect(field('اسم السلعة')).toHaveValue(card.name)
  expect(button('حفظ السلعة')).not.toHaveAttribute('aria-busy')
})

it('shows a refusal that belongs to no field', async () => {
  changeAnswer = () =>
    Response.json({ code: 'PRODUCT_NOT_FOUND', detail: 'السلعة غير موجودة' }, { status: 404 })
  await open()
  await edit(phone.name)
  await save()
  expect(await screen.findByRole('alert')).toHaveTextContent('السلعة غير موجودة')
})

it('offers the remaining categories when the chosen one was deleted', async () => {
  const gone = 'التصنيف غير موجود. اختر تصنيفًا آخر'
  await open()
  await fillNew()
  categories = categories.slice(1)
  changeAnswer = () =>
    Response.json(
      { code: 'VALIDATION_FAILED', detail: 'راجع', errors: { categoryId: gone } },
      { status: 422 },
    )
  await save()
  await waitFor(() => expect(field('التصنيف')).toHaveAccessibleDescription(gone))
  await waitFor(() =>
    expect(within(field('التصنيف')).queryByText('أجهزة خلوية')).not.toBeInTheDocument(),
  )
  expect(field('التصنيف')).toHaveValue('')
  expect(field('اسم السلعة')).toHaveValue(' شاحن سريع ')
})

it('shows the credit when the category became one of cards', async () => {
  const missing = 'أدخل قيمة رصيد أكبر من صفر، بثلاث منازل عشرية كحد أقصى'
  await open()
  await fillNew()
  categories = categories.map((category) => ({ ...category, card: true }))
  changeAnswer = () =>
    Response.json(
      { code: 'VALIDATION_FAILED', detail: 'راجع', errors: { faceValue: missing } },
      { status: 422 },
    )
  await save()
  expect(await screen.findByLabelText(FACE)).toHaveAccessibleDescription(missing)
})

it('stops a product and activates another, and says so', async () => {
  await open()
  await click(`إيقاف ${phone.name}`)
  const message = await screen.findByText(`أُوقفت ${phone.name}`)
  expect(message.closest('[tabindex]')).toHaveFocus()
  await click(`تفعيل ${card.name}`)
  expect(await screen.findByText(`فُعّلت ${card.name}`)).toBeInTheDocument()
  expect(sent).toEqual([
    { method: 'POST', path: '/api/products/1/status', body: { active: false } },
    { method: 'POST', path: '/api/products/7/status', body: { active: true } },
  ])
  await waitFor(() => expect(asked).toHaveLength(3))
})

it('says why a product was not stopped', async () => {
  changeAnswer = () =>
    Response.json({ code: 'PRODUCT_NOT_FOUND', detail: 'السلعة غير موجودة' }, { status: 404 })
  await open()
  await click(`إيقاف ${phone.name}`)
  expect(await screen.findByRole('alert')).toHaveTextContent('السلعة غير موجودة')
})

it('saves and stops once for two clicks', async () => {
  let answer: (response: Response) => void = () => {}
  changeAnswer = () => new Promise((resolve) => (answer = resolve))
  await open()
  await click(`إيقاف ${phone.name}`)
  await click(`إيقاف ${phone.name}`)
  await waitFor(() => expect(sent).toHaveLength(1))
  answer(Response.json({ id: 7, updatedAt: SAVED_AT }))
  await screen.findByText(`أُوقفت ${phone.name}`)
  await edit(card.name)
  await save()
  await save()
  await waitFor(() => expect(sent).toHaveLength(2))
  answer(Response.json({ id: 7, updatedAt: SAVED_AT }))
  await screen.findByText(`حُفظ تعديل ${card.name}`)
  expect(sent).toHaveLength(2)
})

it.each(['إضافة سلعة', `تعديل ${card.name}`])('goes back to the button: %s', async (name) => {
  await open()
  await click(name)
  await screen.findByLabelText('اسم السلعة')
  await click('رجوع')
  expect(button(name)).toHaveFocus()
  expect(sent).toEqual([])
})

it.each([
  ['a VIEWER', { ...admin, role: 'VIEWER' }, false, false],
  ['only adding', custom('PRODUCTS:create'), true, false],
  ['only editing', custom('PRODUCTS:edit'), false, true],
] as const)('shows only the allowed buttons: %s', async (_, user, add, change) => {
  await open(user)
  expect(screen.queryAllByRole('button', { name: 'إضافة سلعة' })).toHaveLength(add ? 1 : 0)
  expect(screen.queryAllByRole('button', { name: /^تعديل/ })).toHaveLength(change ? 2 : 0)
  expect(screen.queryAllByRole('button', { name: /^(إيقاف|تفعيل)/ })).toHaveLength(change ? 2 : 0)
  expect(screen.queryAllByRole('columnheader', { name: 'الإجراء' })).toHaveLength(change ? 1 : 0)
})

function custom(permission: string): CurrentUser {
  return { ...admin, role: 'CUSTOM', permissions: ['PRODUCTS:view', permission] }
}

it('offers to load the list again', async () => {
  fetchMock.mockImplementationOnce(() => Promise.reject(new TypeError('Failed to fetch')))
  show()
  expect(await screen.findByRole('alert')).toHaveTextContent('تعذر الاتصال بالنظام')
  await click('إعادة المحاولة')
  expect(await screen.findByRole('row', { name: /Apple/ })).toBeInTheDocument()
})

// ---- photos

const jpeg = (name = 'new.jpg') =>
  new File([new Uint8Array([0xff, 0xd8, 0xff, 0xe0])], name, { type: 'image/jpeg' })
const PHOTO = 'صورة السلعة (اختياري)'
const preview = () => screen.queryByRole('img', { name: 'معاينة صورة السلعة' })
const pick = (file: File) => userEvent.upload(field(PHOTO), file, { applyAccept: false })
const refuse = (code: string, detail: string) =>
  Response.json({ code, detail, errors: { image: detail } }, { status: 422 })

it('shows the photo of a product, or a placeholder', async () => {
  await open({ ...admin, role: 'VIEWER' })
  const photoOf = (name: RegExp) => screen.getByRole('row', { name }).querySelector('img')
  const placeholder = (name: RegExp) =>
    screen.getByRole('row', { name }).querySelector('[data-placeholder]')
  expect(photoOf(/Apple/)).toHaveAttribute('src', '/api/products/1/image?size=thumb&v=one.jpg')
  // The name is beside it
  expect(photoOf(/Apple/)).toHaveAttribute('alt', '')
  expect(photoOf(/زين/)).toBeNull()
  expect(placeholder(/زين/)).toHaveAttribute('data-placeholder', 'card')
  fireEvent.error(photoOf(/Apple/)!)
  expect(placeholder(/Apple/)).toHaveAttribute('data-placeholder', 'product')
})

it('adds a product, then sends its photo', async () => {
  await open()
  await fillNew()
  expect(screen.getByText('دون صورة')).toBeInTheDocument()
  expect(field(PHOTO)).toHaveAccessibleDescription('JPG أو PNG أو WebP، حتى 5 ميجابايت.')
  const photo = jpeg()
  await pick(photo)
  await waitFor(() => expect(preview()).toHaveAttribute('src', 'blob:new.jpg'))
  expect(sent).toEqual([])
  await save()
  await screen.findByText('أُضيفت شاحن سريع')
  expect(sent.map(({ method, path }) => `${method} ${path}`)).toEqual([
    'POST /api/products',
    'PUT /api/products/251/image',
  ])
  expect(sent[1].body).toBe(photo)
  expect(PreviewUrl.open).toEqual([])
})

it('replaces a photo, and leaves it when nothing was chosen', async () => {
  await open()
  await edit(phone.name)
  expect(preview()).toHaveAttribute('src', '/api/products/1/image?size=thumb&v=one.jpg')
  await save()
  await screen.findByText(`حُفظ تعديل ${phone.name}`)
  expect(sent).toHaveLength(1)
  await edit(phone.name)
  await pick(jpeg('first.jpg'))
  await pick(jpeg('second.jpg'))
  await waitFor(() => expect(preview()).toHaveAttribute('src', 'blob:second.jpg'))
  expect(PreviewUrl.open).toEqual(['blob:second.jpg'])
  await save()
  await waitFor(() => expect(sent).toHaveLength(3))
  expect(sent[2]).toMatchObject({ method: 'PUT', path: '/api/products/1/image' })
  expect((sent[2].body as File).name).toBe('second.jpg')
})

it('removes a photo only when the form is saved', async () => {
  await open()
  await edit(phone.name)
  await click('إزالة الصورة')
  expect(preview()).not.toBeInTheDocument()
  expect(field(PHOTO)).toHaveFocus()
  expect(screen.queryByRole('button', { name: 'إزالة الصورة' })).not.toBeInTheDocument()
  expect(sent).toEqual([])
  await save()
  await screen.findByText(`حُفظ تعديل ${phone.name}`)
  expect(sent[1]).toEqual({ method: 'DELETE', path: '/api/products/1/image', body: undefined })
})

it('sends nothing for a photo that was chosen and removed in a new product', async () => {
  await open()
  await fillNew()
  await pick(jpeg())
  await waitFor(() => expect(preview()).toBeInTheDocument())
  await click('إزالة الصورة')
  await save()
  await screen.findByText('أُضيفت شاحن سريع')
  expect(sent).toHaveLength(1)
})

// TC-22
it('refuses a wrong file at once and keeps the photo that was there', async () => {
  await open()
  await edit(phone.name)
  await pick(new File(['<html>'], 'fake.jpg', { type: 'image/jpeg' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('اختر صورة بصيغة JPG أو PNG أو WebP')
  expect(field(PHOTO)).toHaveAccessibleDescription(/اختر صورة بصيغة/)
  expect(preview()).toHaveAttribute('src', '/api/products/1/image?size=thumb&v=one.jpg')
  // It looks right, and the browser cannot show it
  await pick(jpeg('broken.jpg'))
  await waitFor(() => expect(preview()).toHaveAttribute('src', 'blob:broken.jpg'))
  fireEvent.error(preview()!)
  expect(await screen.findByRole('alert')).toHaveTextContent('تعذر فتح الصورة')
  expect(preview()).toHaveAttribute('src', '/api/products/1/image?size=thumb&v=one.jpg')
  await save()
  await screen.findByText(`حُفظ تعديل ${phone.name}`)
  expect(sent).toHaveLength(1)
})

it('does not add the product again when only its photo was refused', async () => {
  const message = 'أبعاد الصورة كبيرة جدًا. اختر صورة أصغر'
  const answer = changeAnswer
  changeAnswer = (path) =>
    path.endsWith('/image') ? refuse('IMAGE_DIMENSIONS', message) : answer(path)
  await open()
  await fillNew()
  await pick(jpeg())
  await waitFor(() => expect(preview()).toBeInTheDocument())
  await save()
  expect(await screen.findByRole('alert')).toHaveTextContent(
    `حُفظت السلعة دون تغيير الصورة. ${message}`,
  )
  expect(field(PHOTO)).toHaveFocus()
  expect(screen.getByRole('heading', { name: 'تعديل السلعة' })).toBeInTheDocument()
  // The new product is already in the list behind the form
  await waitFor(() => expect(asked).toHaveLength(2))
  changeAnswer = answer
  await save()
  await screen.findByText('أُضيفت شاحن سريع')
  expect(sent.map(({ method, path }) => `${method} ${path}`)).toEqual([
    'POST /api/products',
    'PUT /api/products/251/image',
    'PUT /api/products/251',
    'PUT /api/products/251/image',
  ])
})

it('shows the placeholder in the form when the saved photo is lost', async () => {
  await open()
  await edit(phone.name)
  fireEvent.error(preview()!)
  expect(await screen.findByText('دون صورة')).toBeInTheDocument()
})

it('offers no photo to who may only add products', async () => {
  await open(custom('PRODUCTS:create'))
  await fillNew()
  expect(screen.queryByLabelText(PHOTO)).not.toBeInTheDocument()
  await save()
  await screen.findByText('أُضيفت شاحن سريع')
})
