import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { APP_ROUTE, type CurrentUser } from '../session.ts'
import { DebtorsPage } from './DebtorsPage.tsx'

// As in design/screens/desktop/Main.png
const khaled = {
  id: 3,
  fullName: 'خالد النمر',
  phone: '0790000103',
  lastPayment: '2026-11-02' as string | null,
  late: true,
  remaining: '320.000',
}
const mohammad = {
  ...khaled,
  id: 1,
  fullName: 'محمد العلي',
  phone: '0790000101',
  lastPayment: '2026-12-25',
  late: false,
  remaining: '150.000',
}
const rana = {
  ...khaled,
  id: 5,
  fullName: 'رنا عودة',
  phone: '0770000105',
  lastPayment: null,
  remaining: '70.000',
}
const totals = {
  debt: '540.000',
  lateDebt: '390.000',
  collectedToday: '50.000' as string | null,
  debtors: 3,
}
const admin: CurrentUser = {
  id: 1,
  username: 'owner',
  fullName: 'صاحب المحل',
  role: 'ADMIN',
  mustChangePassword: false,
  permissions: [],
}

const fetchMock = vi.fn<typeof fetch>()
const scrollIntoView = vi.fn()
/** What every list was asked for: q, late and page. */
let asked: string[]
let debtors: (typeof khaled)[]
let total: number | null

beforeEach(() => {
  asked = []
  debtors = [khaled, mohammad, rana]
  total = null
  Element.prototype.scrollIntoView = scrollIntoView
  vi.stubGlobal('fetch', fetchMock)
  fetchMock.mockImplementation(async (input) => {
    const { pathname, searchParams } = new URL(String(input), 'http://shop')
    expect(pathname).toBe('/api/debtors')
    const [q, late, page] = ['q', 'late', 'page'].map((name) => searchParams.get(name)!)
    asked.push(`${q}|${late}|${page}`)
    const items = debtors.filter(
      (d) => d.fullName.includes(q.trim()) && (late !== 'true' || d.late),
    )
    return Response.json({
      totals,
      items,
      page: Number(page),
      size: 20,
      total: total ?? items.length,
    })
  })
})
afterEach(() => {
  vi.unstubAllGlobals()
  fetchMock.mockReset()
  scrollIntoView.mockReset()
})

function show(user: CurrentUser = admin) {
  const router = createMemoryRouter([
    { id: APP_ROUTE, path: '/', loader: () => user, element: <DebtorsPage title="المدينون" /> },
  ])
  render(<RouterProvider router={router} />)
}
async function open(user?: CurrentUser) {
  show(user)
  await screen.findByRole('row', { name: /خالد/ })
}
const custom = (...permissions: string[]): CurrentUser => ({
  ...admin,
  role: 'CUSTOM',
  permissions,
})
const field = () => screen.getByLabelText('بحث في المدينين')
const lateOnly = () => screen.getByRole('button', { name: 'المتأخرون فقط' })
const cells = (name: RegExp) =>
  within(screen.getByRole('row', { name }))
    .getAllByRole('cell')
    .map((cell) => cell.textContent)
const names = () => screen.getAllByRole('rowheader').map((cell) => cell.textContent)
const summary = () =>
  within(screen.getByRole('region', { name: 'ملخص الديون' }))
    .getAllByRole('definition')
    .map((amount) => `${amount.previousSibling?.textContent}: ${amount.textContent}`)

it('shows the totals and who owes', async () => {
  await open()
  expect(screen.getByRole('heading', { level: 1 })).toHaveTextContent('إجمالي الديون على الزبائن')
  expect(document.title).toBe('المدينون | الجزيرة موبيل')
  expect(screen.getByText('540.000')).toBeInTheDocument()
  expect(summary()).toEqual(['المتأخر: 390.000', 'تحصيل اليوم: 50.000', 'المدينون: 3'])

  expect(cells(/خالد/)).toEqual(['1', '079 000 0103', '02/11/2026متأخر', '320.000', 'تسجيل دفعة'])
  expect(cells(/محمد/)[2]).toBe('25/12/2026')
  expect(cells(/رنا/)[2]).toBe('لم يدفع بعدمتأخر')
  expect(screen.getByRole('status')).toHaveTextContent('عدد النتائج: 3')
})

it('leads to the account and the payment of that customer, and to a new invoice', async () => {
  await open()
  expect(screen.getByRole('link', { name: 'تسجيل دفعة من رنا عودة' })).toHaveAttribute(
    'href',
    '/payments/new?customer=5',
  )
  expect(screen.getByRole('link', { name: 'فاتورة جديدة' })).toHaveAttribute(
    'href',
    '/invoices/new',
  )
  expect(screen.getByRole('link', { name: 'رنا عودة' })).toHaveAttribute('href', '/customers/5')
  // An account and a payment for each of the three
  expect(screen.getAllByRole('link')).toHaveLength(7)
})

it('searches once after the typing stops', async () => {
  await open()
  await userEvent.type(field(), 'رنا')
  await waitFor(() => expect(names()).toEqual(['رنا عودة']))
  expect(asked).toEqual(['|false|0', 'رنا|false|0'])
  expect(summary()).toContain('المدينون: 3')

  await userEvent.type(field(), ' علي')
  expect(await screen.findByText('لا يوجد زبون مطابق. جرّب اسمًا أو رقمًا آخر.')).toBeInTheDocument()
})

it('shows only the late ones, together with the search', async () => {
  await open()
  expect(lateOnly()).toHaveAttribute('aria-pressed', 'false')
  await userEvent.click(lateOnly())
  expect(lateOnly()).toHaveAttribute('aria-pressed', 'true')
  await waitFor(() => expect(names()).toEqual(['خالد النمر', 'رنا عودة']))
  await userEvent.type(field(), 'محمد')
  expect(await screen.findByText(/^لا يوجد زبون متأخر مطابق/)).toBeInTheDocument()
  await userEvent.click(lateOnly())
  await waitFor(() => expect(names()).toEqual(['محمد العلي']))
  expect(asked).toEqual(['|false|0', '|true|0', 'محمد|true|0', 'محمد|false|0'])
})

it('sends what is typed with the filter, without waiting for the delay', async () => {
  await open()
  await userEvent.type(field(), 'خالد')
  await userEvent.click(lateOnly())
  await waitFor(() => expect(names()).toEqual(['خالد النمر']))
  await new Promise((resolve) => setTimeout(resolve, 350))
  expect(asked).toEqual(['|false|0', 'خالد|true|0'])
})

it('opens the next page of the same question and goes on counting', async () => {
  total = 45
  await open()
  await userEvent.click(lateOnly())
  await screen.findByText('من 1 إلى 20، المجموع 45')
  await userEvent.click(screen.getByRole('button', { name: 'التالي' }))
  expect(await screen.findByText('من 21 إلى 40، المجموع 45')).toBeInTheDocument()
  expect(cells(/خالد/)[0]).toBe('21')
  expect(scrollIntoView).toHaveBeenCalledOnce()
  await userEvent.click(lateOnly())
  await waitFor(() => expect(asked).toEqual(['|false|0', '|true|0', '|true|1', '|false|0']))
})

it.each([
  ['no debts', false, 'لا توجد ديون على الزبائن.'],
  ['nobody late', true, 'لا يوجد زبون متأخر.'],
])('says why the list is empty: %s', async (_, late, message) => {
  debtors = []
  show()
  await screen.findByText('لا توجد ديون على الزبائن.')
  if (late) await userEvent.click(lateOnly())
  expect(await screen.findByText(message)).toBeInTheDocument()
})

it('offers a VIEWER nothing to change', async () => {
  await open({ ...admin, role: 'VIEWER' })
  expect(screen.getAllByRole('link').map((link) => link.textContent)).toEqual(names())
  expect(screen.queryByRole('columnheader', { name: 'الإجراء' })).not.toBeInTheDocument()
  expect(summary()).toHaveLength(3)
})

it('leaves the payments out for whoever may not see them', async () => {
  debtors = [khaled, mohammad].map((debtor) => ({ ...debtor, lastPayment: null }))
  fetchMock.mockImplementationOnce(async () =>
    Response.json({
      totals: { ...totals, collectedToday: null },
      items: debtors,
      page: 0,
      size: 20,
      total: 2,
    }),
  )
  await open(custom('CUSTOMERS:view', 'INVOICES:view', 'INVOICES:create'))
  expect(summary()).toEqual(['المتأخر: 390.000', 'المدينون: 3'])
  expect(screen.queryByRole('columnheader', { name: 'آخر دفعة' })).not.toBeInTheDocument()
  expect(screen.queryByText('لم يدفع بعد')).not.toBeInTheDocument()
  expect(cells(/خالد/)).toEqual(['1', '079 000 0103', 'متأخر', '320.000'])
  expect(cells(/محمد/)[2]).toBe('')
  expect(screen.getAllByRole('link').map((link) => link.textContent)).toEqual([
    'فاتورة جديدة',
    ...names(),
  ])
})

it('offers to load the list again', async () => {
  fetchMock.mockRejectedValueOnce(new TypeError('Failed to fetch'))
  show()
  expect(await screen.findByRole('alert')).toHaveTextContent('تعذر الاتصال بالنظام')
  expect(screen.getByRole('heading', { level: 1 })).toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: 'إعادة المحاولة' }))
  expect(await screen.findByRole('row', { name: /خالد/ })).toBeInTheDocument()
})
