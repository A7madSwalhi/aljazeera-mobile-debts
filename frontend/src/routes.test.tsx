import { act, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryRouter, RouterProvider, type RouteObject } from 'react-router'
import { createRoutes } from './routes.tsx'
import { sectionGroups, type SectionGroup } from './sections.ts'

const fetchMock = vi.fn<typeof fetch>()
const setupRequired = (required: boolean) =>
  fetchMock.mockImplementation(async () => Response.json({ required }))

async function open(path: string, groups = sectionGroups) {
  const router = createMemoryRouter(createRoutes(groups), { initialEntries: [path] })
  render(<RouterProvider router={router} />)
  await screen.findByRole('heading', { level: 1 })
  return router
}

const menuButton = () => screen.getByRole('button', { name: 'القائمة' })
const heading = () => screen.getByRole('heading', { level: 1 })

beforeEach(() => {
  vi.stubGlobal('fetch', fetchMock)
  setupRequired(false)
})
afterEach(() => {
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
  fetchMock.mockReset()
})

describe('first setup', () => {
  it.each(['/', '/customers', '/no-such-page', '/login', '/setup'])(
    'opens from %s while there is no account',
    async (path) => {
      setupRequired(true)
      const router = await await open(path)
      expect(router.state.location.pathname).toBe('/setup')
      expect(heading()).toHaveTextContent('إعداد النظام لأول مرة')
      expect(screen.queryByRole('navigation')).not.toBeInTheDocument()
    },
  )

  it('is closed and leads to the login once there is an account', async () => {
    const router = await await open('/setup')
    expect(router.state.location.pathname).toBe('/login')
    expect(heading()).toHaveTextContent('تسجيل الدخول')
  })

  it('is not asked about again on every page', async () => {
    const router = await await open('/')
    await act(() => router.navigate('/customers?q=1'))
    await act(() => router.navigate('/customers?q=2'))
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it('shows why when the server does not answer', async () => {
    vi.spyOn(console, 'error').mockImplementation(() => {})
    fetchMock.mockRejectedValue(new TypeError('Failed to fetch'))
    render(<RouterProvider router={createMemoryRouter(createRoutes(sectionGroups))} />)
    expect(await screen.findByRole('alert')).toHaveTextContent('تعذر الاتصال بالنظام')
    expect(screen.getByRole('button', { name: 'إعادة المحاولة' })).toBeInTheDocument()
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
      ['الديون', 'المدينون', 'الزبائن', 'فاتورة جديدة'],
      ['المحل', 'السلع', 'التصنيفات'],
      ['المتابعة', 'التقارير', 'سجل العمليات'],
      ['الإدارة', 'المستخدمون', 'الإعدادات'],
    ])
  })

  it.each(sections)('$path opens the page $title', async ({ path, title }) => {
    await open(path)
    expect(heading()).toHaveTextContent(title)
    expect(document.title).toBe(`${title} | الجزيرة موبيل`)
    // Exactly one: the home address must not match every page
    const current = screen.getAllByRole('link').filter((link) => link.hasAttribute('aria-current'))
    expect(current.map((link) => link.textContent)).toEqual([title])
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
    expect(router.state.location.pathname).toBe('/suppliers')
    expect(heading()).toHaveTextContent('الموردون')
  })
})

describe('other pages', () => {
  it('shows the not found page inside the layout, with a way home', async () => {
    await open('/no-such-page')
    expect(heading()).toHaveTextContent('الصفحة غير موجودة')
    await userEvent.click(screen.getByRole('link', { name: 'الصفحة الرئيسية' }))
    expect(heading()).toHaveTextContent('المدينون')
  })

  it('shows the no permission page inside the layout', async () => {
    await open('/forbidden')
    expect(heading()).toHaveTextContent('لا تملك صلاحية')
    expect(screen.getByRole('navigation')).toBeInTheDocument()
  })

  it('shows the login page without the menu', async () => {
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
      expectOpen(false)
      expect(heading()).toHaveTextContent(title)
      expect(main()).toHaveFocus()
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
    expect(heading()).toHaveTextContent('المدينون')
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
