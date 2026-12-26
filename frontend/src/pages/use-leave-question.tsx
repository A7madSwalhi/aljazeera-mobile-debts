import { useEffect, useRef, useState } from 'react'
import { useBlocker, type Location } from 'react-router'
import { forgetCopy, keepCopy, type DraftRequest } from '../invoice-draft.ts'
import { askBeforeSignOut } from '../layout/use-sign-out.ts'
import { isForced, useCurrentUser } from '../session.ts'
import { SaveDraftDialog } from './SaveDraftDialog.tsx'

const addressOf = ({ pathname, search }: Location) => pathname + search

/**
 * Asks before a page with an unsaved invoice is left, and keeps a copy for what cannot be asked: a
 * reload, and a session that ended. Returns the question, to show on the page.
 */
export function useLeaveQuestion(draft: DraftRequest, isUnsaved: boolean) {
  const user = useCurrentUser()
  const hasCopy = useRef(false)
  /** The user asked to sign out, and waits for the answer. */
  const [signingOut, setSigningOut] = useState<{ go: (leaves: boolean) => void } | null>(null)
  const { requestKey } = draft
  const typed = JSON.stringify(draft)

  useEffect(() => {
    if (isUnsaved) keepCopy(user.id, JSON.parse(typed) as DraftRequest)
    // Only its own: when the form opens, the copy from before a reload still waits for an answer
    else if (hasCopy.current) forgetCopy(requestKey)
    hasCopy.current = isUnsaved
  }, [user.id, requestKey, typed, isUnsaved])

  // The menu leads to this same page too, and leaves the form as it is
  const blocker = useBlocker(
    ({ currentLocation, nextLocation }) =>
      isUnsaved &&
      !isForced(nextLocation) &&
      addressOf(currentLocation) !== addressOf(nextLocation),
  )

  useEffect(() => {
    if (!isUnsaved) return
    const stopAsking = askBeforeSignOut(() => new Promise((go) => setSigningOut({ go })))
    // The tab may be closing for good. The browser asks in its own words
    const warn = (event: BeforeUnloadEvent) => event.preventDefault()
    window.addEventListener('beforeunload', warn)
    return () => {
      stopAsking()
      window.removeEventListener('beforeunload', warn)
    }
  }, [isUnsaved])

  function answer(leaves: boolean) {
    if (leaves) forgetCopy(requestKey)
    if (signingOut) {
      signingOut.go(leaves)
      setSigningOut(null)
    } else if (leaves) blocker.proceed?.()
    else blocker.reset?.()
  }

  if (!signingOut && blocker.state !== 'blocked') return null
  return (
    <SaveDraftDialog
      title="لم تُحفظ الفاتورة"
      message="احفظها كمسودة لتكملها لاحقًا، أو اتركها دون حفظ. المسودة ليست دينًا، ولا تُحسب على الزبون حتى تحفظ الفاتورة."
      draft={draft}
      closeLabel="البقاء في الصفحة"
      onClose={() => answer(false)}
      onSaved={() => answer(true)}
      onDiscard={() => answer(true)}
    />
  )
}
