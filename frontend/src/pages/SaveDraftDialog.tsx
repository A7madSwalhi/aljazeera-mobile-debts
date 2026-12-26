import { useRef, useState } from 'react'
import { api, ApiError } from '../api/client.ts'
import { Alert } from '../components/Alert.tsx'
import { Button } from '../components/Button.tsx'
import { Dialog } from '../components/Dialog.tsx'
import type { DraftRequest } from '../invoice-draft.ts'
import { newRequestKey } from '../request-key.ts'

type SaveDraftDialogProps = {
  title: string
  message: string
  draft: DraftRequest
  /** Escape too: nothing is saved and nothing is lost. */
  closeLabel: string
  onClose: () => void
  onSaved: (id: number) => void
  onDiscard: () => void
}

/** What to do with an invoice that is not saved. Render it only while the question is open. */
export function SaveDraftDialog({
  title,
  message,
  draft,
  closeLabel,
  onClose,
  onSaved,
  onDiscard,
}: SaveDraftDialogProps) {
  const saving = useRef(false)
  const [busy, setBusy] = useState(false)
  const [failure, setFailure] = useState<ApiError | null>(null)
  // One for this question, so that a lost answer does not leave two copies
  const [otherKey] = useState(newRequestKey)

  /** Another tab changed the draft, and what it saved must stay. */
  const isChanged = failure?.code === 'DRAFT_CHANGED'
  /** The answer to the save of the invoice was lost. */
  const isCompleted = failure?.code === 'DRAFT_COMPLETED'

  async function save(asNew: boolean) {
    // A ref, because a double click arrives before the state changes
    if (saving.current) return
    saving.current = true
    setBusy(true)
    try {
      const { id } = await api.post<{ id: number }>(
        '/api/invoices/drafts',
        asNew ? { ...draft, requestKey: otherKey, version: null } : draft,
      )
      onSaved(id)
    } catch (error) {
      if (!(error instanceof ApiError)) throw error
      setFailure(error)
      // Not after a success: a second click may arrive before the question closes
      saving.current = false
      setBusy(false)
    }
  }

  const unlessSaving = (action: () => void) => () => {
    if (!saving.current) action()
  }

  return (
    <Dialog
      open
      title={title}
      closeLabel={closeLabel}
      onClose={unlessSaving(onClose)}
      actions={
        <>
          {!isCompleted && (
            <Button busy={busy} onClick={() => save(isChanged)}>
              {isChanged ? 'حفظ كمسودة جديدة' : 'حفظ كمسودة'}
            </Button>
          )}
          <Button variant="secondary" busy={busy} onClick={unlessSaving(onDiscard)}>
            ترك دون حفظ
          </Button>
        </>
      }
    >
      <p>{message}</p>
      {failure && (
        <Alert tone="danger">
          <p>{failure.message}</p>
          {[...new Set(Object.values(failure.errors))].map((error) => (
            <p key={error}>{error}</p>
          ))}
        </Alert>
      )}
    </Dialog>
  )
}
