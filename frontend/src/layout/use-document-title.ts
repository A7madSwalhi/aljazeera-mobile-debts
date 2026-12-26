import { useLayoutEffect } from 'react'

/** The title of the browser tab. It changes together with the heading, and not a moment later. */
export function useDocumentTitle(title: string) {
  useLayoutEffect(() => {
    document.title = `${title} | الجزيرة موبيل`
  }, [title])
}
