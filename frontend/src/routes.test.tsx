import { act, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { createMemoryRouter, RouterProvider, type RouteObject } from 'react-router'
import { createRoutes } from './routes.tsx'
import { sectionGroups, type SectionGroup } from './sections.ts'

function open(path: string, groups = sectionGroups) {
  const router = createMemoryRouter(createRoutes(groups), { initialEntries: [path] })
  render(<RouterProvider router={router} />)
  return router
}

const menuButton = () => screen.getByRole('button', { name: 'القائمة' })
const heading = () => screen.getByRole('heading', { level: 1 })

afterEach(() => vi.restoreAllMocks())

describe('sections', () => {
  const sections = sectionGroups.flatMap((group) => group.sections)

  it('shows the groups and sections of the design in order', () => {
    open('/')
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

  it.each(sections)('$path opens the page $title', ({ path, title }) => {
    open(path)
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
    const router = open('/', groups)
    await userEvent.click(screen.getByRole('link', { name: 'الموردون' }))
    expect(router.state.location.pathname).toBe('/suppliers')
    expect(heading()).toHaveTextContent('الموردون')
  })
})

describe('other pages', () => {
  it('shows the not found page inside the layout, with a way home', async () => {
    open('/no-such-page')
    expect(heading()).toHaveTextContent('الصفحة غير موجودة')
    await userEvent.click(screen.getByRole('link', { name: 'الصفحة الرئيسية' }))
    expect(heading()).toHaveTextContent('المدينون')
  })

  it('shows the no permission page inside the layout', () => {
    open('/forbidden')
    expect(heading()).toHaveTextContent('لا تملك صلاحية')
    expect(screen.getByRole('navigation')).toBeInTheDocument()
  })

  it('shows the login page without the menu', () => {
    open('/login')
    expect(heading()).toHaveTextContent('تسجيل الدخول')
    expect(screen.queryByRole('navigation')).not.toBeInTheDocument()
  })

  it('shows an Arabic message when a page breaks', () => {
    vi.spyOn(console, 'error').mockImplementation(() => {})
    const [root] = createRoutes(sectionGroups)
    const Broken = () => {
      throw new Error('broken')
    }
    const routes = [{ ...root, children: [{ path: '/', element: <Broken /> }] } as RouteObject]
    render(<RouterProvider router={createMemoryRouter(routes)} />)
    expect(screen.getByRole('alert')).toHaveTextContent('حدث خطأ غير متوقع.')
  })
})

describe('menu', () => {
  const main = () => screen.getByRole('main')

  function expectOpen(open: boolean) {
    expect(menuButton()).toHaveAttribute('aria-expanded', String(open))
    expect(main().hasAttribute('inert')).toBe(open)
  }

  it('opens and closes with its button', async () => {
    open('/')
    expectOpen(false)
    await userEvent.click(menuButton())
    expectOpen(true)
    await userEvent.click(menuButton())
    expectOpen(false)
  })

  it('closes on Escape and returns the focus to the button', async () => {
    open('/')
    await userEvent.click(menuButton())
    await userEvent.tab()
    expect(screen.getByRole('link', { name: 'المدينون' })).toHaveFocus()
    await userEvent.keyboard('{Escape}')
    expectOpen(false)
    expect(menuButton()).toHaveFocus()
  })

  it('leaves Escape alone while it is closed', async () => {
    open('/')
    await userEvent.keyboard('{Escape}')
    expect(menuButton()).not.toHaveFocus()
  })

  it.each(['الزبائن', 'المدينون'])(
    'closes on choosing %s and moves the focus to the page',
    async (title) => {
      open('/')
      await userEvent.click(menuButton())
      await userEvent.click(screen.getByRole('link', { name: title }))
      expectOpen(false)
      expect(heading()).toHaveTextContent(title)
      expect(main()).toHaveFocus()
    },
  )

  it('closes on a click on the page behind it', async () => {
    open('/')
    await userEvent.click(menuButton())
    await userEvent.click(main().parentElement!)
    expectOpen(false)
  })

  it('closes when the back button changes the page', async () => {
    const router = open('/')
    await act(() => router.navigate('/customers'))
    await userEvent.click(menuButton())
    await act(() => router.navigate(-1))
    expect(heading()).toHaveTextContent('المدينون')
    expectOpen(false)
  })

  it('closes when the window becomes wide', async () => {
    const media = new EventTarget() as MediaQueryList
    vi.spyOn(window, 'matchMedia').mockReturnValue(media)
    open('/')
    await userEvent.click(menuButton())
    act(() => void media.dispatchEvent(new Event('change')))
    expectOpen(false)
  })
})
