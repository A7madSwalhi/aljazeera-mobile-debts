import { useEffect, type ReactNode } from 'react'

type PageProps = {
  title: string
  /** The main button of the page, beside the heading. */
  action?: ReactNode
  children?: ReactNode
}

/** A page inside the layout: sets the browser tab title and shows the heading. */
export function Page({ title, action, children }: PageProps) {
  useEffect(() => {
    document.title = `${title} | الجزيرة موبيل`
  }, [title])

  return (
    <>
      <div className="flex flex-wrap items-center justify-between gap-4">
        <h1 className="text-[36px] leading-normal">{title}</h1>
        {action}
      </div>
      {children}
    </>
  )
}
