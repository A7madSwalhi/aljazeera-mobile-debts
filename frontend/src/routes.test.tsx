import { act, cleanup, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryRouter, RouterProvider, type RouteObject } from 'react-router'
import { api } from './api/client.ts'
import { usePermission } from './permissions.ts'
import { createRoutes } from './routes.tsx'
import { sectionGroups, type SectionGroup } from './sections.ts'
import {
  openLoginWithoutSession,
  openPasswordChangeWhenRequired,
  type CurrentUser,
} from './session.ts'

const fetchMock = vi.fn<typeof fetch>()
const owner: CurrentUser = {
  id: 1,
  username: 'owner',
  fullName: 'صاحب المحل',
  role: 'ADMIN',
  mustChangePassword: false,
  permissions: [],
}
/** What the server knows. The tests change it as an ADMIN, a timeout or another tab would. */
const server = { setupRequired: false, user: owner as CurrentUser | null, logout: 204 }

const NEEDS_CHANGE = { code: 'PASSWORD_CHANGE_REQUIRED', detail: 'غيّر كلمة السر المؤقتة للمتابعة.' }
/** All that a temporary password reaches. */
const openWithTemporary = ['csrf', 'me', 'password', 'logout'].map((name) => `/api/auth/${name}`)

const noDebtors = {
  totals: { debt: '0.000', lateDebt: '0.000', collectedToday: '0.000', debtors: 0 },
  items: [],
  page: 0,
  size: 20,
  total: 0,
}
const emptyReport = {
  filters: ['كل الفترات'],
  customer: null,
  totals: { totalAmount: '0.000', paid: '0.000', remaining: '0.000' },
  items: [],
  page: 0,
  size: 20,
  total: 0,
}
/** The first page has a heading of its own, and not its name in the menu. */
const DEBTORS = 'إجمالي الديون على الزبائن'

async function answer(path: string): Promise<Response> {
  if (server.user && !server.user.mustChangePassword && path.startsWith('/api/products?'))
    return Response.json({ items: [], page: 0, size: 20, total: 0, brands: [] })
  if (server.user && !server.user.mustChangePassword && path.startsWith('/api/customers?'))
    return Response.json({ items: [], page: 0, size: 20, total: 0 })
  if (server.user && !server.user.mustChangePassword && path.startsWith('/api/debtors?'))
    return Response.json(noDebtors)
  if (server.user && !server.user.mustChangePassword && path.startsWith('/api/reports/'))
    return Response.json(emptyReport)
  if (server.user && !server.user.mustChangePassword && path.startsWith('/api/audit-logs?'))
    return Response.json({ items: [], page: 0, size: 20, total: 0 })
  if (server.user && !server.user.mustChangePassword && path.startsWith('/api/invoices?'))
    return Response.json({ items: [], page: 0, size: 20, total: 0 })
  if (server.user?.mustChangePassword && !openWithTemporary.includes(path))
    return Response.json(NEEDS_CHANGE, { status: 403 })
  switch (path) {
    case '/api/auth/password':
      server.user = { ...server.user!, mustChangePassword: false }
      return new Response(null, { status: 204 })
    case '/api/setup':
      return Response.json({ required: server.setupRequired })
    case '/api/auth/csrf':
      return Response.json({ headerName: 'X-CSRF-TOKEN', token: 't' })
    case '/api/users':
    case '/api/categories':
    case '/api/audit-logs/users':
    case '/api/brand-names':
      return Response.json([])
    case '/api/settings':
      return Response.json({
        shopName: 'الجزيرة موبيل',
        lateDays: 30,
        backupTime: '23:00',
        backupKeep: 30,
        updatedAt: '',
      })
    case '/api/backups':
      return Response.json({
        status: { lastSuccessAt: null, problem: null, reason: null },
        backups: [],
      })
    case '/api/backups/status':
      return Response.json({ lastSuccessAt: null, problem: null, reason: null })
    case '/api/checks':
      return Response.json({
        books: { checkedAt: '2026-12-27T06:00:00Z', failed: false, differences: [] },
        clock: { now: new Date().toISOString(), lastOperationAt: null, behind: false },
      })
    case '/api/auth/logout':
      if (server.logout === 204) server.user = null
      return new Response(null, { status: server.logout })
    default:
      return server.user
        ? Response.json(server.user)
        : Response.json({ code: 'UNAUTHENTICATED', detail: 'سجّل الدخول.' }, { status: 401 })
  }
}

async function open(path: string, groups = sectionGroups) {
  const router = createMemoryRouter(createRoutes(groups), { initialEntries: [path] })
  openLoginWithoutSession(router)
  openPasswordChangeWhenRequired(router)
  render(<RouterProvider router={router} />)
  await screen.findByRole('heading', { level: 1 })
  return router
}

const menuButton = () => screen.getByRole('button', { name: 'القائمة' })
const heading = () => screen.getByRole('heading', { level: 1 })

beforeEach(() => {
  vi.stubGlobal('fetch', fetchMock)
  fetchMock.mockImplementation((path) => answer(String(path)))
  Object.assign(server, { setupRequired: false, user: owner, logout: 204 })
})
afterEach(() => {
  sessionStorage.clear()
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
  fetchMock.mockReset()
})

describe('first setup', () => {
  it.each(['/', '/customers', '/no-such-page', '/login', '/setup'])(
    'opens from %s while there is no account',
    async (path) => {
      Object.assign(server, { setupRequired: true, user: null })
      const router = await open(path)
      expect(router.state.location.pathname).toBe('/setup')
      expect(heading()).toHaveTextContent('إعداد النظام لأول مرة')
      expect(screen.queryByRole('navigation')).not.toBeInTheDocument()
    },
  )

  it('is closed and leads to the login once there is an account', async () => {
    server.user = null
    const router = await open('/setup')
    expect(router.state.location.pathname).toBe('/login')
    expect(heading()).toHaveTextContent('تسجيل الدخول')
  })

  it('shows why when the server does not answer', async () => {
    vi.spyOn(console, 'error').mockImplementation(() => {})
    fetchMock.mockRejectedValue(new TypeError('Failed to fetch'))
    render(<RouterProvider router={createMemoryRouter(createRoutes(sectionGroups))} />)
    expect(await screen.findByRole('alert')).toHaveTextContent('تعذر الاتصال بالنظام')
    expect(screen.getByRole('button', { name: 'إعادة المحاولة' })).toBeInTheDocument()
  })
})

describe('page protection', () => {
  const ENDED = 'انتهت الجلسة. سجّل الدخول مرة أخرى.'
  const address = (router: { state: { location: { pathname: string; search: string } } }) =>
    router.state.location.pathname + router.state.location.search

  // TC-01
  it.each([
    ['/', '/login'],
    ['/customers', '/login?from=%2Fcustomers'],
    ['/customers?q=1', '/login?from=%2Fcustomers%3Fq%3D1'],
    ['/users', '/login?from=%2Fusers'],
    ['/no-such-page', '/login?from=%2Fno-such-page'],
    ['/password', '/login?from=%2Fpassword'],
  ])('%s leads to %s without a session', async (path, login) => {
    server.user = null
    const router = await open(path)
    expect(address(router)).toBe(login)
    expect(heading()).toHaveTextContent('تسجيل الدخول')
    expect(screen.queryByText(ENDED)).not.toBeInTheDocument()
  })

  it.each([
    ['/login', '/'],
    ['/login?from=%2Fcustomers', '/customers'],
    ['/login?from=https%3A%2F%2Fevil.example', '/'],
  ])('%s opens %s for a signed-in user', async (login, page) => {
    expect(address(await open(login))).toBe(page)
  })

  it('checks the session again on every navigation, and says that it ended', async () => {
    const router = await open('/')
    server.user = null
    await userEvent.click(screen.getByRole('link', { name: 'الزبائن' }))
    expect(await screen.findByText(ENDED)).toBeInTheDocument()
    expect(address(router)).toBe('/login?from=%2Fcustomers')
  })

  it('opens the login when a request of a page finds no session', async () => {
    const router = await open('/customers?q=1')
    server.user = null
    // Two at once, as a page that loads two lists
    await act(() => Promise.allSettled([api.get('/api/customers'), api.get('/api/products')]))
    expect(await screen.findByText(ENDED)).toBeInTheDocument()
    expect(address(router)).toBe('/login?from=%2Fcustomers%3Fq%3D1')
  })

  it('asks nothing while the page is idle', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    await open('/')
    // The page asks for its list and for the backups once, and is idle after the answers
    await screen.findByText('لا توجد ديون على الزبائن.')
    await vi.waitFor(() =>
      expect(fetchMock.mock.calls.map(([path]) => path)).toContain('/api/backups/status'),
    )
    const requests = fetchMock.mock.calls.length
    await act(() => vi.advanceTimersByTimeAsync(60 * 60 * 1000))
    vi.useRealTimers()
    expect(fetchMock).toHaveBeenCalledTimes(requests)
  })
})

describe('a temporary password', () => {
  const temporary: CurrentUser = { ...owner, mustChangePassword: true }
  const address = (router: { state: { location: { pathname: string; search: string } } }) =>
    router.state.location.pathname + router.state.location.search

  async function changePassword() {
    await userEvent.type(screen.getByLabelText('كلمة السر الحالية'), 'Temporary-2026')
    await userEvent.type(screen.getByLabelText('كلمة السر الجديدة'), 'My-own-2026')
    await userEvent.type(screen.getByLabelText('تأكيد كلمة السر'), 'My-own-2026{Enter}')
    await userEvent.click(await screen.findByRole('link', { name: 'متابعة إلى النظام' }))
  }

  it.each([
    ['/', '/password', '/'],
    ['/customers?q=1', '/password?from=%2Fcustomers%3Fq%3D1', '/customers?q=1'],
    ['/login?from=%2Freports', '/password?from=%2Freports', '/reports'],
    ['/setup', '/password', '/'],
    ['/no-such-page', '/password?from=%2Fno-such-page', '/no-such-page'],
  ])('leads from %s to its change, then to the page', async (path, change, page) => {
    server.user = temporary
    const router = await open(path)
    expect(address(router)).toBe(change)
    expect(heading()).toHaveTextContent('تغيير كلمة السر')
    expect(screen.queryByRole('navigation')).not.toBeInTheDocument()
    await changePassword()
    await screen.findByRole('navigation', { name: 'الأقسام' })
    expect(address(router)).toBe(page)
  })

  it('has no way back, but can leave', async () => {
    server.user = temporary
    const router = await open('/customers')
    expect(screen.queryByRole('link', { name: 'رجوع دون تغيير' })).not.toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'خروج' }))
    expect(await screen.findByRole('heading', { name: 'تسجيل الدخول' })).toBeInTheDocument()
    expect(address(router)).toBe('/login')
  })

  it('leads to its change when a request of an open page is refused', async () => {
    const router = await open('/customers')
    server.user = temporary
    await act(() => Promise.allSettled([api.get('/api/customers'), api.get('/api/products')]))
    expect(await screen.findByRole('heading', { name: 'تغيير كلمة السر' })).toBeInTheDocument()
    expect(address(router)).toBe('/password?from=%2Fcustomers')
  })
})

describe('user area', () => {
  it('opens the change of the password, and returns to the same page', async () => {
    const router = await open('/customers?q=1')
    await userEvent.click(screen.getByRole('link', { name: 'كلمة السر' }))
    expect(await screen.findByRole('heading', { name: 'تغيير كلمة السر' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'خروج' })).not.toBeInTheDocument()
    await userEvent.click(screen.getByRole('link', { name: 'رجوع دون تغيير' }))
    expect(await screen.findByRole('heading', { name: 'الزبائن' })).toBeInTheDocument()
    expect(router.state.location.search).toBe('?q=1')
  })

  const userArea = () => logout().closest('header')
  const logout = () => screen.getByRole('button', { name: 'خروج' })

  it.each([
    ['ADMIN', 'صاحب المحل، صلاحية كاملة'],
    ['VIEWER', 'صاحب المحل، مشاهدة فقط'],
    ['CUSTOM', 'صاحب المحل، صلاحيات مخصصة'],
  ] as const)('shows the name and the role of %s', async (role, text) => {
    server.user = { ...owner, role }
    await open('/')
    expect(userArea()).toHaveTextContent(text)
  })

  it('follows a change of the user on the next navigation', async () => {
    await open('/')
    server.user = { ...owner, role: 'VIEWER' }
    await userEvent.click(screen.getByRole('link', { name: 'الزبائن' }))
    await waitFor(() => expect(userArea()).toHaveTextContent('مشاهدة فقط'))
  })

  it('signs out, and the back button does not open the page again', async () => {
    const router = await open('/')
    await act(() => router.navigate('/customers'))
    await userEvent.click(logout())
    expect(await screen.findByRole('heading', { name: 'تسجيل الدخول' })).toBeInTheDocument()
    expect(router.state.location.search).toBe('')
    expect(screen.queryByText(/انتهت الجلسة/)).not.toBeInTheDocument()

    await act(() => router.navigate(-1))
    expect(router.state.location.pathname).toBe('/login')
    expect(screen.queryByRole('navigation')).not.toBeInTheDocument()
  })

  it('stays, and says so, when the logout did not reach the server', async () => {
    const router = await open('/')
    server.logout = 500
    await userEvent.click(logout())
    expect(await screen.findByRole('alert')).toHaveTextContent('حدث خطأ في النظام')
    expect(router.state.location.pathname).toBe('/')
    server.logout = 204
    await userEvent.click(logout())
    expect(await screen.findByRole('heading', { name: 'تسجيل الدخول' })).toBeInTheDocument()
  })

  it('opens the login when the session ended before the logout', async () => {
    await open('/')
    server.logout = 401
    server.user = null
    await userEvent.click(logout())
    expect(await screen.findByText(/انتهت الجلسة/)).toBeInTheDocument()
  })
})

describe('sections', () => {
  const sections = sectionGroups.flatMap((group) => group.sections)

  it('shows the groups and sections of the design in order', async () => {
    await open('/')
    const menu = screen.getByRole('navigation', { name: 'الأقسام' })
    expect(
      within(menu)
        .getAllByRole('list')
        .map((list) => [
          list.getAttribute('aria-labelledby') &&
            document.getElementById(list.getAttribute('aria-labelledby')!)?.textContent,
          ...within(list)
            .getAllByRole('link')
            .map((link) => link.textContent),
        ]),
    ).toEqual([
      ['الديون', 'المدينون', 'الزبائن', 'الفواتير', 'فاتورة جديدة'],
      ['المحل', 'السلع', 'التصنيفات'],
      ['المتابعة', 'التقارير', 'سجل العمليات'],
      ['الإدارة', 'المستخدمون', 'الإعدادات'],
    ])
  })

  it.each(sections)('$path opens the page $title', async ({ path, title }) => {
    await open(path)
    expect(heading()).toHaveTextContent(path === '/' ? DEBTORS : title)
    // An effect sets it, which may run just after the heading appears
    await waitFor(() => expect(document.title).toBe(`${title} | الجزيرة موبيل`))
    // Exactly one: the home address must not match every page
    const current = screen.getAllByRole('link').filter((link) => link.hasAttribute('aria-current'))
    expect(current.map((link) => link.textContent)).toEqual([title])
  })

  it('keeps the list of invoices current on the page of an invoice, not of a new one', async () => {
    const router = await open('/invoices')
    const link = screen.getByRole('link', { name: 'الفواتير' })
    await act(() => router.navigate('/invoices/0'))
    expect(link).toHaveAttribute('aria-current', 'page')
    await act(() => router.navigate('/invoices/new'))
    expect(link).not.toHaveAttribute('aria-current')
  })

  it('needs one line for a new section', async () => {
    const [first, ...rest] = sectionGroups
    const groups: SectionGroup[] = [
      {
        ...first,
        sections: [
          ...first.sections,
          { path: '/suppliers', title: 'الموردون', access: 'ADMIN', icon: 'M4 4h7v7H4z' },
        ],
      },
      ...rest,
    ]
    const router = await open('/', groups)
    await userEvent.click(screen.getByRole('link', { name: 'الموردون' }))
    await waitFor(() => expect(heading()).toHaveTextContent('الموردون'))
    expect(router.state.location.pathname).toBe('/suppliers')
  })
})

describe('permissions', () => {
  const menu = () =>
    within(screen.getByRole('navigation', { name: 'الأقسام' }))
      .queryAllByRole('link')
      .map((link) => link.textContent)
  const custom = (...permissions: string[]): CurrentUser => ({
    ...owner,
    role: 'CUSTOM',
    permissions,
  })
  const viewer: CurrentUser = { ...owner, role: 'VIEWER' }

  it.each([
    [
      'a VIEWER',
      viewer,
      ['المدينون', 'الزبائن', 'الفواتير', 'السلع', 'التصنيفات', 'التقارير', 'سجل العمليات'],
    ],
    [
      'some permissions',
      custom('PRODUCTS:view', 'INVOICES:view', 'INVOICES:create'),
      ['الفواتير', 'فاتورة جديدة', 'السلع', 'التصنيفات'],
    ],
    ['invoices to view only', custom('INVOICES:view'), ['الفواتير']],
    ['no permission', custom(), []],
  ])('shows only the allowed sections with %s, and refuses the others', async (_, user, titles) => {
    server.user = user
    const router = await open('/')
    expect(menu()).toEqual(titles)
    // No title of a group without sections
    expect(screen.queryByText('الإدارة')).not.toBeInTheDocument()

    // `/` leads to the first of them, which its own tests cover
    const [, ...others] = sectionGroups.flatMap((group) => group.sections)
    for (const { path, title } of others) {
      await act(() => router.navigate(path))
      expect(heading()).toHaveTextContent(titles.includes(title) ? title : 'لا تملك صلاحية')
      expect(router.state.location.pathname).toBe(path)
    }
  })

  describe('the first page', () => {
    const currentLinks = () =>
      screen
        .getAllByRole('link')
        .filter((link) => link.hasAttribute('aria-current'))
        .map((link) => link.textContent)

    it.each([
      ['ADMIN', owner, '/', 'المدينون'],
      ['VIEWER', viewer, '/', 'المدينون'],
      ['customers', custom('CUSTOMERS:view', 'REPORTS:view'), '/', 'المدينون'],
      ['invoices', custom('INVOICES:view', 'INVOICES:create'), '/invoices', 'الفواتير'],
      ['invoices to view only', custom('INVOICES:view'), '/invoices', 'الفواتير'],
      ['the log and products', custom('AUDIT_LOGS:view', 'PRODUCTS:view'), '/products', 'السلع'],
      ['the log', custom('AUDIT_LOGS:view'), '/audit-log', 'سجل العمليات'],
    ])('of %s is the first allowed section', async (_, user, path, title) => {
      server.user = user
      for (const start of ['/', '/login', '/setup']) {
        const router = await open(start)
        expect(await screen.findByRole('heading', { level: 1 })).toHaveTextContent(
          path === '/' ? DEBTORS : title,
        )
        expect(router.state.location.pathname).toBe(path)
        expect(currentLinks()).toEqual([title])
        cleanup()
      }
    })

    it('says why with nothing', async () => {
      server.user = custom()
      const router = await open('/')
      expect(heading()).toHaveTextContent('لا تملك صلاحية')
      expect(router.state.location.pathname).toBe('/')
    })

    it('is not used for the address of another section', async () => {
      server.user = custom('REPORTS:view')
      const router = await open('/login?from=%2Fcustomers')
      expect(heading()).toHaveTextContent('لا تملك صلاحية')
      expect(router.state.location.pathname).toBe('/customers')
    })

    it('takes one place in the history', async () => {
      server.user = custom('REPORTS:view')
      const router = await open('/no-such-page')
      await userEvent.click(screen.getByRole('link', { name: 'الصفحة الرئيسية' }))
      expect(await screen.findByRole('heading', { name: 'التقارير' })).toBeInTheDocument()
      await act(() => router.navigate(-1))
      expect(heading()).toHaveTextContent('الصفحة غير موجودة')
    })

    it('does not hold the back button after a permission is removed', async () => {
      server.user = custom('CUSTOMERS:view', 'PRODUCTS:view')
      const router = await open('/customers')
      await userEvent.click(screen.getByRole('link', { name: 'المدينون' }))
      await userEvent.click(screen.getByRole('link', { name: 'السلع' }))
      server.user = custom('REPORTS:view')
      await act(() => router.navigate(-1))
      expect(await screen.findByRole('heading', { name: 'التقارير' })).toBeInTheDocument()
      expect(router.state.location.pathname).toBe('/reports')
      await act(() => router.navigate(-1))
      expect(router.state.location.pathname).toBe('/customers')
      expect(heading()).toHaveTextContent('لا تملك صلاحية')
    })
  })

  it('follows a change by an ADMIN on the next navigation', async () => {
    server.user = custom('CUSTOMERS:view', 'REPORTS:view')
    await open('/')
    server.user = custom('CUSTOMERS:view')
    await userEvent.click(screen.getByRole('link', { name: 'التقارير' }))
    await waitFor(() => expect(heading()).toHaveTextContent('لا تملك صلاحية'))
    expect(menu()).toEqual(['المدينون', 'الزبائن'])
  })

  it('hides a button from whoever may not use it', async () => {
    function AddCustomer() {
      return usePermission('CUSTOMERS:create') && <button>إضافة زبون</button>
    }
    const [root] = createRoutes(sectionGroups)
    const [app] = root.children!
    const routes = [
      { ...root, children: [{ ...app, children: [{ path: '/', element: <AddCustomer /> }] }] },
    ] as RouteObject[]
    const show = async (user: CurrentUser) => {
      server.user = user
      const { unmount } = render(<RouterProvider router={createMemoryRouter(routes)} />)
      await screen.findByRole('navigation')
      const shown = screen.queryByRole('button', { name: 'إضافة زبون' }) !== null
      unmount()
      return shown
    }
    expect(await show(custom('CUSTOMERS:view', 'CUSTOMERS:create'))).toBe(true)
    expect(await show(custom('CUSTOMERS:view'))).toBe(false)
    expect(await show(viewer)).toBe(false)
  })
})

describe('other pages', () => {
  it('shows the not found page inside the layout, with a way home', async () => {
    await open('/no-such-page')
    expect(heading()).toHaveTextContent('الصفحة غير موجودة')
    await userEvent.click(screen.getByRole('link', { name: 'الصفحة الرئيسية' }))
    await waitFor(() => expect(heading()).toHaveTextContent(DEBTORS))
  })

  it('shows the login page without the menu', async () => {
    server.user = null
    await open('/login')
    expect(heading()).toHaveTextContent('تسجيل الدخول')
    expect(screen.queryByRole('navigation')).not.toBeInTheDocument()
  })

  it('shows an Arabic message when a page breaks', async () => {
    vi.spyOn(console, 'error').mockImplementation(() => {})
    const [root] = createRoutes(sectionGroups)
    const Broken = () => {
      throw new Error('broken')
    }
    const routes = [{ ...root, children: [{ path: '/', element: <Broken /> }] } as RouteObject]
    render(<RouterProvider router={createMemoryRouter(routes)} />)
    expect(await screen.findByRole('alert')).toHaveTextContent('حدث خطأ غير متوقع.')
  })
})

describe('menu', () => {
  const main = () => screen.getByRole('main')

  function expectOpen(open: boolean) {
    expect(menuButton()).toHaveAttribute('aria-expanded', String(open))
    expect(main().hasAttribute('inert')).toBe(open)
  }

  it('opens and closes with its button', async () => {
    await open('/')
    expectOpen(false)
    await userEvent.click(menuButton())
    expectOpen(true)
    await userEvent.click(menuButton())
    expectOpen(false)
  })

  it('closes on Escape and returns the focus to the button', async () => {
    await open('/')
    await userEvent.click(menuButton())
    await userEvent.tab()
    expect(screen.getByRole('link', { name: 'المدينون' })).toHaveFocus()
    await userEvent.keyboard('{Escape}')
    expectOpen(false)
    expect(menuButton()).toHaveFocus()
  })

  it('leaves Escape alone while it is closed', async () => {
    await open('/')
    await userEvent.keyboard('{Escape}')
    expect(menuButton()).not.toHaveFocus()
  })

  it.each(['الزبائن', 'المدينون'])(
    'closes on choosing %s and moves the focus to the page',
    async (title) => {
      await open('/')
      await userEvent.click(menuButton())
      await userEvent.click(screen.getByRole('link', { name: title }))
      await waitFor(() => {
        expectOpen(false)
        expect(heading()).toHaveTextContent(title === 'المدينون' ? DEBTORS : title)
        expect(main()).toHaveFocus()
      })
    },
  )

  it('closes on a click on the page behind it', async () => {
    await open('/')
    await userEvent.click(menuButton())
    await userEvent.click(main().parentElement!)
    expectOpen(false)
  })

  it('closes when the back button changes the page', async () => {
    const router = await open('/')
    await act(() => router.navigate('/customers'))
    await userEvent.click(menuButton())
    await act(() => router.navigate(-1))
    expect(heading()).toHaveTextContent(DEBTORS)
    expectOpen(false)
  })

  it('closes when the window becomes wide', async () => {
    const media = new EventTarget() as MediaQueryList
    vi.spyOn(window, 'matchMedia').mockReturnValue(media)
    await open('/')
    await userEvent.click(menuButton())
    act(() => void media.dispatchEvent(new Event('change')))
    expectOpen(false)
  })
})
