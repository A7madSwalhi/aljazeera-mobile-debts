import { useId, useLayoutEffect, useRef, type ReactNode } from 'react'
import { Button } from './Button.tsx'

type DialogProps = {
  open: boolean
  title: string
  /** Called by the close button and by Escape. */
  onClose: () => void
  closeLabel?: string
  /** Buttons shown before the close button. */
  actions?: ReactNode
  children: ReactNode
}

/** The native modal dialog: the browser traps the focus and returns it on close. */
export function Dialog({
  open,
  title,
  onClose,
  closeLabel = 'رجوع',
  actions,
  children,
}: DialogProps) {
  const dialog = useRef<HTMLDialogElement>(null)
  const heading = useRef<HTMLHeadingElement>(null)
  const titleId = useId()

  // Layout effect: on unmount it must close while still in the page, or the focus is lost
  useLayoutEffect(() => {
    const element = dialog.current
    if (!open || !element) return
    element.showModal()
    // Not on the first button, so that Enter cannot confirm something unread
    heading.current?.focus()
    return () => element.close()
  }, [open])

  return (
    <dialog
      ref={dialog}
      aria-labelledby={titleId}
      className="sheet m-auto max-h-[calc(100dvh-28px)] w-[min(560px,calc(100%-28px))] max-w-none overflow-y-auto p-5 text-ink backdrop:bg-ink/60 tablet:p-7"
      onCancel={(event) => {
        // A file field inside the dialog sends the same event when its picker is dismissed
        if (event.target !== event.currentTarget) return
        // Stays open until the parent says otherwise
        event.preventDefault()
        onClose()
      }}
      onClose={(event) => {
        // Browsers may close on a second Escape without asking, so tell the parent
        if (open && !event.currentTarget.open) onClose()
      }}
    >
      {open && (
        <div className="flex flex-col gap-5">
          <h2 ref={heading} id={titleId} tabIndex={-1} className="text-[22px]">
            {title}
          </h2>
          {children}
          <div className="flex flex-wrap gap-3">
            {actions}
            <Button variant="secondary" onClick={onClose}>
              {closeLabel}
            </Button>
          </div>
        </div>
      )}
    </dialog>
  )
}
