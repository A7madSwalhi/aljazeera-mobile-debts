import { useEffect, useState } from 'react'
import { api, ApiError } from '../api/client.ts'
import type { Category } from './CategoryForm.tsx'

/** All the categories. Null until the first answer. */
export function useCategories() {
  const [categories, setCategories] = useState<Category[] | null>(null)
  const [failure, setFailure] = useState('')
  const [version, setVersion] = useState(0)

  useEffect(() => {
    const request = new AbortController()
    api.get<Category[]>('/api/categories', request.signal).then(
      (list) => {
        setCategories(list)
        setFailure('')
      },
      (error: unknown) => {
        if (request.signal.aborted) return
        setFailure(error instanceof ApiError ? error.message : String(error))
      },
    )
    // A newer list is on its way, or the page is closed
    return () => request.abort()
  }, [version])

  return { categories, failure, reload: () => setVersion((current) => current + 1) }
}
