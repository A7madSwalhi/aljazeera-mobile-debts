import { Link } from 'react-router'
import { usePermission } from '../permissions.ts'

/** Above the heading of a page about one customer. Nothing for a user who may not see customers. */
export function BackToAccount({ id, name }: { id: number | string; name?: string }) {
  if (!usePermission('CUSTOMERS:view')) return null
  return (
    <Link
      to={`/customers/${id}`}
      className="-my-2 inline-flex min-h-11 items-center self-start font-medium"
    >
      <span className="wrap-anywhere">
        العودة إلى حساب {name === undefined ? 'الزبون' : <bdi>{name}</bdi>}
      </span>
    </Link>
  )
}
