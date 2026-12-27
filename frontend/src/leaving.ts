import { useLocation, useNavigation } from 'react-router'

/**
 * Whether another page is about to open. The session is asked for first, and an address that this
 * page writes in the meantime would cancel the link that the user pressed.
 */
export function useLeaving() {
  const next = useNavigation().location?.pathname
  const { pathname } = useLocation()
  return next !== undefined && next !== pathname
}
