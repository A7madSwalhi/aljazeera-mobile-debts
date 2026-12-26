import { useRef, useState, type ReactNode } from 'react'
import { flushSync } from 'react-dom'
import { api, ApiError } from '../api/client.ts'
import { Alert } from '../components/Alert.tsx'
import { Button } from '../components/Button.tsx'
import { Dialog } from '../components/Dialog.tsx'
import { Field } from '../components/Field.tsx'
import { checkReason, cleanReason } from '../void-reason.ts'

type VoidDialogProps<Answer> = {
  title: string
  path: `/api/${string}/void`
  /** An example of a reason. */
  placeholder: string
  /** The codes that say that the page shows something old. */
  outdatedCodes: string[]
  /** False while it is not known yet what the void would do. */
  ready?: boolean
  onVoided: (answer: Answer) => void
  onOutdated: (error: ApiError) => void
  onClose: () => void
  /** What the void does. */
  children: ReactNode
}

/** The question before voiding an invoice or a payment, with its reason. */
export function VoidDialog<Answer>({
  title,
  path,
  placeholder,
  outdatedCodes,
  ready = true,
  onVoided,
  onOutdated,
  onClose,
  children,
}: VoidDialogProps<Answer>) {
  const box = useRef<HTMLDivElement>(null)
  const saving = useRef(false)
  const [busy, setBusy] = useState(false)
  const [reason, setReason] = useState('')
  const [error, setError] = useState<string>()
  const [failure, setFailure] = useState('')

  function showError(message: string) {
    flushSync(() => setError(message))
    box.current?.querySelector('input')?.focus()
  }

  async function confirm() {
    const problem = checkReason(reason)
    if (problem) {
      showError(problem)
      return
    }
    // A ref, because a second click arrives before the state changes
    if (saving.current) return
    saving.current = true
    setBusy(true)
    setFailure('')
    try {
      onVoided(await api.post<Answer>(path, { reason: cleanReason(reason) }))
    } catch (thrown) {
      if (!(thrown instanceof ApiError)) throw thrown
      if (thrown.code && outdatedCodes.includes(thrown.code)) onOutdated(thrown)
      else if (thrown.errors.reason) showError(thrown.errors.reason)
      else setFailure(thrown.message)
    } finally {
      saving.current = false
      setBusy(false)
    }
  }

  return (
    <Dialog
      open
      title={title}
      // While it is saving nobody can say any more that nothing changed
      onClose={() => !saving.current && onClose()}
      actions={
        ready && (
          <Button variant="danger" busy={busy} onClick={() => void confirm()}>
            نعم، تأكيد الإلغاء
          </Button>
        )
      }
    >
      {children}
      {ready && (
        <div ref={box}>
          <Field
            label="سبب الإلغاء"
            placeholder={placeholder}
            value={reason}
            error={error}
            onChange={(value) => {
              setReason(value)
              setError(undefined)
            }}
          />
        </div>
      )}
      {failure && <Alert tone="danger">{failure}</Alert>}
    </Dialog>
  )
}
