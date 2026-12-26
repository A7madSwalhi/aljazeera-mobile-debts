import { useRouteLoaderData, type createBrowserRouter } from 'react-router'
import { api, ApiError, onPasswordChangeRequired, onUnauthorized } from './api/client.ts'
import { forgetAllCopies, forgetCopiesOfOthers } from './invoice-draft.ts'

/** The answer of GET /api/auth/me. */
export type CurrentUser = {
  id: number
  username: string
  fullName: string
  role: 'ADMIN' | 'VIEWER' | 'CUSTOM'
  /** The password is temporary, and must be changed before anything else. */
  mustChangePassword: boolean
  /** Only for CUSTOM, such as CUSTOMERS:view. The role decides for the others. */
  permissions: string[]
}

export const LOGIN_PATH = '/login'
export const PASSWORD_PATH = '/password'

/** The route around every page that needs a user. Its loader reads the user on each navigation. */
export const APP_ROUTE = 'app'

/** The signed-in user, inside the pages that need one. */
export const useCurrentUser = () => useRouteLoaderData(APP_ROUTE) as CurrentUser

/** Marks this browser tab as signed in, to tell an ended session from a first visit. */
const SIGNED_IN = 'signed-in'

/** The signed-in user, or null without a session. */
export async function loadUser(signal?: AbortSignal): Promise<CurrentUser | null> {
  try {
    const user = await api.get<CurrentUser>('/api/auth/me', signal)
    sessionStorage.setItem(SIGNED_IN, 'yes')
    forgetCopiesOfOthers(user.id)
    return user
  } catch (error) {
    if (error instanceof ApiError && error.status === 401) return null
    throw error
  }
}

export async function signOut() {
  await api.post('/api/auth/logout')
  sessionStorage.removeItem(SIGNED_IN)
  // The next user of this device must not find them
  forgetAllCopies()
}

/**
 * The state of a navigation that no page may hold back with a question: the session has ended, or
 * the user has already answered.
 */
export const FORCED = { forced: true }

export const isForced = ({ state }: { state: unknown }) =>
  (state as typeof FORCED | null)?.forced === true

/** On the login page: the user was signed in and did not sign out, so say why they are here. */
export const hasSessionEnded = () => sessionStorage.getItem(SIGNED_IN) !== null

type Address = { pathname: string; search: string }

function pathFrom(path: string, { pathname, search }: Address) {
  const page = pathname + search
  return page === '/' ? path : `${path}?${new URLSearchParams({ from: page })}`
}

/** The login page, remembering the page to return to. */
export const loginPathFrom = (page: Address) => pathFrom(LOGIN_PATH, page)

/** The page that changes the password, remembering the page to return to. */
export const passwordPathFrom = (page: Address) => pathFrom(PASSWORD_PATH, page)

/** The page asked for before the login or the change of the password. Anyone can write the address, so only our own pages. */
export function requestedPage(search: string): string {
  const from = new URLSearchParams(search).get('from') ?? '/'
  const url = URL.parse(from, window.location.origin)
  // A path that starts with two slashes is the address of another site
  if (url?.origin !== window.location.origin || url.pathname.startsWith('//')) return '/'
  return url.pathname === LOGIN_PATH ? '/' : url.pathname + url.search + url.hash
}

/** When any request finds that the session has ended, the login page opens. */
export function openLoginWithoutSession(router: ReturnType<typeof createBrowserRouter>) {
  onUnauthorized(() => {
    const { location } = router.state
    if (location.pathname !== LOGIN_PATH)
      void router.navigate(loginPathFrom(location), { replace: true, state: FORCED })
  })
}

/** When any request is refused for a temporary password, the page that changes it opens. */
export function openPasswordChangeWhenRequired(router: ReturnType<typeof createBrowserRouter>) {
  onPasswordChangeRequired(() => {
    const { location } = router.state
    if (location.pathname !== PASSWORD_PATH)
      void router.navigate(passwordPathFrom(location), { replace: true, state: FORCED })
  })
}
