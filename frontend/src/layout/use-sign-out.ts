import { useRef, useState } from 'react'
import { useNavigate } from 'react-router'
import { ApiError } from '../api/client.ts'
import { LOGIN_PATH, signOut } from '../session.ts'

/** Signs out and opens the login page. The failure is the message when it did not work. */
export function useSignOut() {
  const navigate = useNavigate()
  const leaving = useRef(false)
  const [failure, setFailure] = useState('')

  async function leave() {
    if (leaving.current) return
    leaving.current = true
    setFailure('')
    try {
      await signOut()
      await navigate(LOGIN_PATH)
    } catch (error) {
      if (!(error instanceof ApiError)) throw error
      // Without a session the login page opens by itself
      if (error.status !== 401) setFailure(error.message)
    } finally {
      leaving.current = false
    }
  }

  return { leave, failure }
}
