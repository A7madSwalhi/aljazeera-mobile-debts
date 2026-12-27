import { useRef, useState } from 'react'
import { useNavigate } from 'react-router'
import { ApiError } from '../api/client.ts'
import { FORCED, LOGIN_PATH, signOut } from '../session.ts'

/** Whether the user still wants to sign out. */
type Question = () => Promise<boolean>

const questions = new Set<Question>()

/** Before the session ends, because nothing can be saved after it. Returns how to stop asking. */
export function askBeforeSignOut(question: Question) {
  questions.add(question)
  return () => void questions.delete(question)
}

async function isConfirmed() {
  for (const question of [...questions]) if (!(await question())) return false
  return true
}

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
      if (!(await isConfirmed())) return
      await signOut()
      await navigate(LOGIN_PATH, { state: FORCED })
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
