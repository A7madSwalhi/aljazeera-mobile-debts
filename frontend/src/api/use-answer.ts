import { useEffect, useState } from 'react'
import { api, ApiError } from './client.ts'

/** What a page reads when it opens. After `reload` the last answer stays until the new one. */
export function useAnswer<T>(path: `/api/${string}`) {
  const [answer, setAnswer] = useState<T | null>(null)
  const [failure, setFailure] = useState<{ status: number; message: string } | null>(null)
  const [attempt, setAttempt] = useState(0)

  useEffect(() => {
    const request = new AbortController()
    api.get<T>(path, request.signal).then(setAnswer, (error: unknown) => {
      if (request.signal.aborted) return
      setFailure(
        error instanceof ApiError
          ? { status: error.status, message: error.message }
          : { status: 0, message: String(error) },
      )
    })
    return () => request.abort()
  }, [path, attempt])

  function reload() {
    setFailure(null)
    setAttempt((current) => current + 1)
  }

  return { answer, failure, reload }
}
