import { useEffect, type ReactNode } from 'react'

/** A page inside the layout: sets the browser tab title and shows the heading. */
export function Page({ title, children }: { title: string; children?: ReactNode }) {
  useEffect(() => {
    document.title = `${title} | الجزيرة موبيل`
  }, [title])

  return (
    <>
      <h1 className="text-[36px] leading-normal">{title}</h1>
      {children}
    </>
  )
}
