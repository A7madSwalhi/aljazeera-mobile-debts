import { useEffect, useState } from 'react'
import { useLocation, useNavigate } from 'react-router'
import { copiesOf, forgetCopy } from '../invoice-draft.ts'
import { SaveDraftDialog } from '../pages/SaveDraftDialog.tsx'
import { usePermission } from '../permissions.ts'
import { useCurrentUser } from '../session.ts'
import { askBeforeSignOut } from './use-sign-out.ts'

/**
 * After a reload or a new login: asks the same user about the invoice that was typed before it. The
 * layout is new then, so it asks once, and not about a form that opens later.
 */
export function ReturnedInvoice() {
  const user = useCurrentUser()
  const canSave = usePermission('INVOICES:create')
  const navigate = useNavigate()
  const { pathname } = useLocation()
  const [copies, setCopies] = useState(() => copiesOf(user.id))
  const [isAsking, setAsking] = useState(true)
  const [signingOut, setSigningOut] = useState<{ go: (leaves: boolean) => void } | null>(null)
  const copy = canSave ? copies.at(0) : undefined
  const isWaiting = copy !== undefined

  // Signing out removes the copies, so "not now" ends there
  useEffect(() => {
    if (!isWaiting) return
    return askBeforeSignOut(
      () =>
        new Promise((go) => {
          setSigningOut({ go })
          setAsking(true)
        }),
    )
  }, [isWaiting])

  if (!copy || !isAsking) return null

  function finish(requestKey: string) {
    forgetCopy(requestKey)
    const others = copies.slice(1)
    setCopies(others)
    if (others.length === 0) answerSignOut(true)
    return others.length === 0
  }

  function answerSignOut(leaves: boolean) {
    signingOut?.go(leaves)
    setSigningOut(null)
  }

  return (
    <SaveDraftDialog
      key={copy.requestKey}
      title="لديك فاتورة لم تُحفظ"
      message={`كتبتها قبل إعادة تحميل الصفحة أو انتهاء الجلسة، وعدد السلع فيها ${copy.items.length}. احفظها كمسودة لتكملها، أو اتركها دون حفظ.`}
      draft={copy}
      closeLabel={signingOut ? 'البقاء في النظام' : 'ليس الآن'}
      onClose={() => {
        setAsking(false)
        answerSignOut(false)
      }}
      onDiscard={() => finish(copy.requestKey)}
      onSaved={(id) => {
        if (!finish(copy.requestKey) || signingOut) return
        // Back to the invoice for whoever was writing it
        void navigate(pathname === '/invoices/new' ? `${pathname}?draft=${id}` : '/invoices/drafts')
      }}
    />
  )
}
