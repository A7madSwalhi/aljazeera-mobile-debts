import { useCallback, useEffect, useRef, useState } from 'react'
import { flushSync } from 'react-dom'
import { Outlet, ScrollRestoration, useLocation } from 'react-router'
import type { SectionGroup } from '../sections.ts'
import { BackupWarning } from './BackupWarning.tsx'
import { CheckWarning } from './CheckWarning.tsx'
import { ReturnedInvoice } from './ReturnedInvoice.tsx'
import { Sidebar } from './Sidebar.tsx'

/** Same as --breakpoint-desktop in tokens.css, which media queries cannot read. */
const DESKTOP = '(width >= 1180px)'

export function Layout({ groups }: { groups: SectionGroup[] }) {
  const { key } = useLocation()
  // Belongs to one visit of a page, so any navigation closes the menu, the back button included
  const [openAt, setOpenAt] = useState<string | null>(null)
  const open = openAt === key
  const close = useCallback(() => setOpenAt(null), [])
  const main = useRef<HTMLElement>(null)

  useEffect(() => {
    // The wide layout has no menu button, so an open menu would leave the page inert
    const desktop = window.matchMedia(DESKTOP)
    desktop.addEventListener('change', close)
    return () => desktop.removeEventListener('change', close)
  }, [close])

  function choose() {
    // The chosen link is about to disappear with the menu, and an inert page cannot take the focus
    flushSync(close)
    main.current?.focus({ preventScroll: true })
  }

  return (
    <div className="flex min-h-dvh flex-col desktop:flex-row">
      <Sidebar
        groups={groups}
        open={open}
        onToggle={() => setOpenAt(open ? null : key)}
        onClose={close}
        onChoose={choose}
      />
      {/* While the menu is open the page ignores clicks, so a click on it closes the menu */}
      <div className="min-w-0 flex-1" onClick={open ? close : undefined}>
        <main
          ref={main}
          tabIndex={-1}
          inert={open}
          className="mx-auto flex max-w-280 flex-col gap-5 px-3.5 pt-5 pb-10 outline-none tablet:gap-7 tablet:px-8 tablet:pt-9 tablet:pb-14"
        >
          <CheckWarning />
          <BackupWarning />
          <Outlet />
        </main>
      </div>
      <ReturnedInvoice />
      <ScrollRestoration />
    </div>
  )
}
