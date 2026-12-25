import { useRef, useState } from 'react'
import { useNavigate } from 'react-router'
import { ApiError } from '../api/client.ts'
import { LOGIN_PATH, signOut, useCurrentUser, type CurrentUser } from '../session.ts'

const roleNames: Record<CurrentUser['role'], string> = {
  ADMIN: 'صلاحية كاملة',
  VIEWER: 'مشاهدة فقط',
  CUSTOM: 'صلاحيات مخصصة',
}

/** Who is signed in, and the way out, at the end of the menu. */
export function UserArea({ className }: { className: string }) {
  const user = useCurrentUser()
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

  return (
    <div className={`border-t border-green-hover px-3 pt-2.5 text-[15px] ${className}`}>
      <p className="wrap-anywhere">
        <bdi>{user.fullName}</bdi>، {roleNames[user.role]}
      </p>
      {/* S-08 adds the password link before the logout */}
      <button
        type="button"
        onClick={leave}
        className="min-h-11 min-w-11 cursor-pointer text-start underline underline-offset-5"
      >
        خروج
      </button>
      {failure && (
        <p role="alert" className="font-semibold">
          {failure}
        </p>
      )}
    </div>
  )
}
