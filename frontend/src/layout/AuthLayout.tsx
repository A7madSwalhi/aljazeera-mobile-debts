import type { ReactNode } from 'react'
import { Emblem, Logo } from './Logo.tsx'
import { Page } from './Page.tsx'

type AuthLayoutProps = {
  title: string
  subtitle: string
  children: ReactNode
}

/** The pages before the login: a form beside the shop emblem, without the menu. */
export function AuthLayout({ title, subtitle, children }: AuthLayoutProps) {
  return (
    <div className="flex min-h-dvh">
      <main className="mx-auto flex w-full max-w-140 flex-col justify-center gap-7 px-14 py-10 min-[901px]:mx-0 min-[901px]:flex-none">
        <Logo tone="onPaper" className="h-23 w-48.5 flex-none" />
        <div className="flex flex-col gap-1.5">
          <Page title={title}>
            <p className="text-muted">{subtitle}</p>
          </Page>
        </div>
        {children}
      </main>
      <div className="relative hidden min-w-0 flex-1 items-center justify-center overflow-hidden bg-green min-[901px]:flex">
        <StarPattern />
        <div className="relative max-w-[calc(100%-2rem)] border-2 border-gold bg-green p-14 outline outline-offset-6 outline-gold">
          <Emblem className="size-75 max-w-full" />
        </div>
      </div>
    </div>
  )
}

const cornerStar =
  'M26 0L18.4 7.6L18.4 18.4L7.6 18.4L0 26L-7.6 18.4L-18.4 18.4L-18.4 7.6L-26 0L-18.4 -7.6L-18.4 -18.4L-7.6 -18.4L0 -26L7.6 -18.4L18.4 -18.4L18.4 -7.6Z'

function StarPattern() {
  return (
    <svg aria-hidden="true" className="absolute inset-0 size-full">
      <pattern id="auth-stars" width="120" height="120" patternUnits="userSpaceOnUse">
        <g strokeWidth="1.5" className="fill-none stroke-green-hover">
          <path d="M102.5 77.6L84.9 84.9L77.6 102.5L60 95.2L42.4 102.5L35.1 84.9L17.5 77.6L24.8 60L17.5 42.4L35.1 35.1L42.4 17.5L60 24.8L77.6 17.5L84.9 35.1L102.5 42.4L95.2 60Z" />
          <path d="M84 69.9L74.1 74.1L69.9 84L60 79.9L50.1 84L45.9 74.1L36 69.9L40.1 60L36 50.1L45.9 45.9L50.1 36L60 40.1L69.9 36L74.1 45.9L84 50.1L79.9 60Z" />
          {/* A quarter of the same star in every corner */}
          {['0 0', '120 0', '0 120', '120 120'].map((corner) => (
            <path key={corner} d={cornerStar} transform={`translate(${corner})`} />
          ))}
        </g>
      </pattern>
      <rect width="100%" height="100%" fill="url(#auth-stars)" />
    </svg>
  )
}
