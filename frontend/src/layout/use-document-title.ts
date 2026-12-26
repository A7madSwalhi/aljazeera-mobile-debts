import { useEffect } from 'react'

/** The title of the browser tab. */
export function useDocumentTitle(title: string) {
  useEffect(() => {
    document.title = `${title} | الجزيرة موبيل`
  }, [title])
}
