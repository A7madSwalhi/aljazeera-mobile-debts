import { Link } from 'react-router'
import { usePermission } from '../permissions.ts'

type CustomerLinkProps = { id: number | string; name: string }

/** The name of a customer, which opens the account for a user who may see customers. */
export function CustomerLink({ id, name }: CustomerLinkProps) {
  const text = <bdi className="wrap-anywhere">{name}</bdi>
  if (!usePermission('CUSTOMERS:view')) return text
  return (
    <Link to={`/customers/${id}`} className="inline-flex min-h-11 min-w-11 items-center">
      {text}
    </Link>
  )
}
