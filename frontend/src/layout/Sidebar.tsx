import { useEffect, useId, useRef } from 'react'
import { NavLink, useLocation } from 'react-router'
import { can } from '../permissions.ts'
import type { SectionGroup } from '../sections.ts'
import { useCurrentUser } from '../session.ts'
import { Logo } from './Logo.tsx'
import { UserArea } from './UserArea.tsx'

type SidebarProps = {
  groups: SectionGroup[]
  /** Only matters below the desktop width, where the menu is behind a button. */
  open: boolean
  onToggle: () => void
  onClose: () => void
  onChoose: () => void
}

/** Fixed beside the page on wide screens, and a top bar with a menu button below that. */
export function Sidebar({ groups, open, onToggle, onClose, onChoose }: SidebarProps) {
  const user = useCurrentUser()
  const menuId = useId()
  const button = useRef<HTMLButtonElement>(null)

  useEffect(() => {
    if (!open) return
    function closeOnEscape(event: KeyboardEvent) {
      if (event.key !== 'Escape') return
      button.current?.focus()
      onClose()
    }
    document.addEventListener('keydown', closeOnEscape)
    return () => document.removeEventListener('keydown', closeOnEscape)
  }, [open, onClose])

  return (
    <header className="relative border-b border-gold bg-green text-paper desktop:w-66 desktop:flex-none desktop:border-e desktop:border-b-0">
      <Edge />
      <div className="flex flex-wrap items-center justify-between gap-3 px-4 py-3 tablet:px-6 tablet:py-3.5 desktop:sticky desktop:top-0 desktop:h-dvh desktop:flex-col desktop:flex-nowrap desktop:items-stretch desktop:justify-start desktop:gap-4.5 desktop:overflow-y-auto desktop:ps-4 desktop:pe-7.5 desktop:pt-6">
        <Logo className="h-18 w-38 flex-none" />
        <button
          ref={button}
          type="button"
          aria-expanded={open}
          aria-controls={menuId}
          onClick={onToggle}
          className="min-h-11 cursor-pointer border border-gold-light px-4 font-bold hover:bg-green-hover desktop:hidden"
        >
          القائمة
        </button>
        <nav
          id={menuId}
          aria-label="الأقسام"
          className={`${open ? 'grid' : 'hidden'} basis-full grid-cols-[repeat(auto-fit,minmax(170px,1fr))] gap-4 desktop:flex desktop:basis-auto desktop:flex-col desktop:gap-3`}
        >
          {groups
            .map(({ title, sections }) => ({
              title,
              sections: sections.filter(({ access }) => can(user, access)),
            }))
            .filter(({ sections }) => sections.length > 0)
            .map((group) => (
              <Group key={group.title} group={group} onChoose={onChoose} />
            ))}
        </nav>
        <UserArea
          className={`${open ? 'block' : 'hidden'} basis-full desktop:mt-auto desktop:block desktop:basis-auto`}
        />
      </div>
    </header>
  )
}

function Group({ group, onChoose }: { group: SectionGroup; onChoose: () => void }) {
  const titleId = useId()
  const { pathname } = useLocation()
  // Another section, such as /invoices/new, is not a page of /invoices
  const isSection = group.sections.some(({ path }) => path === pathname)
  return (
    <div>
      <p id={titleId} className="px-3 pb-1.5 text-sm leading-[1.6] text-gold-light">
        {group.title}
      </p>
      <ul aria-labelledby={titleId} className="flex flex-col gap-0.5">
        {group.sections.map(({ path, title, icon }) => (
          <li key={path}>
            <NavLink
              to={path}
              end={path === '/' || isSection}
              onClick={onChoose}
              className="flex min-h-11 items-center gap-3 px-3 font-medium whitespace-nowrap text-paper no-underline not-aria-[current=page]:hover:bg-green-hover aria-[current=page]:bg-paper aria-[current=page]:font-bold aria-[current=page]:text-green"
            >
              <svg
                aria-hidden="true"
                viewBox="0 0 24 24"
                className="size-5 flex-none fill-none stroke-current stroke-[1.8]"
                strokeLinecap="round"
                strokeLinejoin="round"
              >
                <path d={icon} />
              </svg>
              {title}
            </NavLink>
          </li>
        ))}
      </ul>
    </div>
  )
}

/** The gold pattern between the sidebar and the page. */
function Edge() {
  return (
    <svg
      aria-hidden="true"
      className="absolute inset-y-0 end-0 hidden h-full w-3.5 border-s border-green-hover fill-gold desktop:block"
    >
      <pattern id="sidebar-edge" width="14" height="28" patternUnits="userSpaceOnUse">
        <path d="M12 9.1L9.9 9.9L9.1 12L7 11.1L4.9 12L4.1 9.9L2 9.1L2.9 7L2 4.9L4.1 4.1L4.9 2L7 2.9L9.1 2L9.9 4.1L12 4.9L11.1 7Z" />
        <path d="M7 17.5L10.2 21L7 24.5L3.8 21Z" />
      </pattern>
      <rect width="14" height="100%" fill="url(#sidebar-edge)" />
    </svg>
  )
}
