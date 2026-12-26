import { useEffect, useRef, useState, type MouseEvent, type ReactNode } from 'react'
import { Button } from './Button.tsx'
import { Card } from './Card.tsx'

type ConfirmStepProps = {
  title: string
  confirmLabel: string
  backLabel: string
  /** Return the promise of the save: until it settles, both buttons ignore clicks. */
  onConfirm: () => void | Promise<void>
  onBack: () => void
  children: ReactNode
}

/** The review before every financial save. */
export function ConfirmStep({
  title,
  confirmLabel,
  backLabel,
  onConfirm,
  onBack,
  children,
}: ConfirmStepProps) {
  const container = useRef<HTMLDivElement>(null)
  const saving = useRef(false)
  const [busy, setBusy] = useState(false)

  // The form with the focused button is gone, so move the focus to what replaced it
  useEffect(() => container.current?.focus(), [])

  async function confirm({ detail }: MouseEvent) {
    // The second half of a double click on the button that opened the review would accept it unread
    if (detail > 1) return
    // A ref, because a second click arrives before the state changes
    if (saving.current) return
    saving.current = true
    setBusy(true)
    try {
      await onConfirm()
    } finally {
      saving.current = false
      setBusy(false)
    }
  }

  return (
    <div ref={container} tabIndex={-1} role="group" aria-label={title}>
      <Card title={title}>
        <div className="flex flex-col gap-5">
          {children}
          <div className="flex flex-wrap gap-3">
            <Button className="flex-[1_1_200px]" busy={busy} onClick={confirm}>
              {confirmLabel}
            </Button>
            <Button variant="secondary" className="flex-[1_1_140px]" busy={busy} onClick={onBack}>
              {backLabel}
            </Button>
          </div>
        </div>
      </Card>
    </div>
  )
}
