import { Link, useLocation } from 'react-router'
import { roleNames } from '../permissions.ts'
import { passwordPathFrom, useCurrentUser } from '../session.ts'
import { useSignOut } from './use-sign-out.ts'

const action = 'min-h-11 min-w-11 text-start text-paper underline underline-offset-5'

/** Who is signed in, their password and the way out, at the end of the menu. */
export function UserArea({ className }: { className: string }) {
  const user = useCurrentUser()
  const location = useLocation()
  const { leave, failure } = useSignOut()

  return (
    <div className={`border-t border-green-hover px-3 pt-2.5 text-[15px] ${className}`}>
      <p className="wrap-anywhere">
        <bdi>{user.fullName}</bdi>، {roleNames[user.role]}
      </p>
      <div className="flex gap-5">
        <Link to={passwordPathFrom(location)} className={`inline-flex items-center ${action}`}>
          كلمة السر
        </Link>
        <button type="button" onClick={leave} className={`cursor-pointer ${action}`}>
          خروج
        </button>
      </div>
      {failure && (
        <p role="alert" className="font-semibold">
          {failure}
        </p>
      )}
    </div>
  )
}
