import { useEffect, type ReactNode } from 'react'

type PageProps = {
  title: string
  /** The way back, above the heading. */
  back?: ReactNode
  /** Beside the heading, such as the status of an invoice. */
  badge?: ReactNode
  /** One line under the heading. */
  subtitle?: ReactNode
  /** The buttons of the page, beside the heading. */
  action?: ReactNode
  children?: ReactNode
}

/** A page inside the layout: sets the browser tab title and shows the heading. */
export function Page({ title, back, badge, subtitle, action, children }: PageProps) {
  useEffect(() => {
    document.title = `${title} | الجزيرة موبيل`
  }, [title])

  return (
    <>
      {back}
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div className="flex min-w-0 flex-col gap-1.5">
          <div className="flex flex-wrap items-center gap-3.5">
            <h1 className="text-[36px] leading-normal">{title}</h1>
            {badge}
          </div>
          {subtitle && <p className="text-muted wrap-anywhere">{subtitle}</p>}
        </div>
        {action}
      </div>
      {children}
    </>
  )
}
