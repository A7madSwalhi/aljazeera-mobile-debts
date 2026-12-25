import { useId, useRef, useState } from 'react'
import { flushSync } from 'react-dom'
import { api, ApiError } from '../api/client.ts'
import { Alert } from '../components/Alert.tsx'
import { Button } from '../components/Button.tsx'
import { Money } from '../components/Money.tsx'
import type { Customer } from './CustomerForm.tsx'

type CustomerStatusProps = {
  customer: Customer
  busy: boolean
  /** Runs one request of the form at a time. */
  request: (work: () => Promise<void>) => Promise<void>
  onChanged: () => void
  /** The customer may have changed since the list was loaded. */
  onRefused: () => void
}

/** Deactivates or activates a customer, after a question in the same place. */
export function CustomerStatus({
  customer: { id, fullName, active, remaining },
  busy,
  request,
  onChanged,
  onRefused,
}: CustomerStatusProps) {
  const helpId = useId()
  const question = useRef<HTMLParagraphElement>(null)
  const opener = useRef<HTMLButtonElement>(null)
  const failureBox = useRef<HTMLDivElement>(null)
  const [asking, setAsking] = useState(false)
  const [failure, setFailure] = useState('')
  // Read as text, never as a number. The server decides again
  const owes = active && /[1-9]/.test(remaining)

  function ask() {
    flushSync(() => {
      setFailure('')
      setAsking(true)
    })
    // Not on a button, so that a second Enter cannot answer unread
    question.current?.focus()
  }

  function cancel() {
    flushSync(() => setAsking(false))
    opener.current?.focus()
  }

  const change = () =>
    request(async () => {
      try {
        await api.post(`/api/customers/${id}/status`, { active: !active })
        onChanged()
      } catch (error) {
        if (!(error instanceof ApiError)) throw error
        flushSync(() => {
          setAsking(false)
          setFailure(error.message)
        })
        failureBox.current?.focus()
        onRefused()
      }
    })

  return (
    <div className="mt-5 flex flex-col gap-5 border-t border-line pt-5">
      {failure && (
        <div ref={failureBox} tabIndex={-1} className="outline-none">
          <Alert tone="warn">{failure}</Alert>
        </div>
      )}
      <div
        className="flex flex-wrap items-center justify-between gap-3"
        // The buttons replace each other here, so the second half of a double click is ignored
        onClickCapture={(event) => {
          if (event.detail > 1) event.stopPropagation()
        }}
      >
        {asking ? (
          <>
            <p
              ref={question}
              tabIndex={-1}
              className="flex-[1_1_320px] font-semibold wrap-anywhere outline-none"
            >
              متأكد من {active ? 'إيقاف' : 'تفعيل'} {fullName}؟
            </p>
            <div className="flex gap-3">
              <Button
                variant={active ? 'danger' : 'primary'}
                busy={busy}
                onClick={() => void change()}
              >
                {active ? 'نعم، أوقفه' : 'نعم، فعّله'}
              </Button>
              <Button variant="secondary" className="px-3.5!" busy={busy} onClick={cancel}>
                لا
              </Button>
            </div>
          </>
        ) : (
          <>
            <p id={helpId} className="flex-[1_1_320px] text-muted">
              {owes ? (
                <>
                  لا يمكن إيقافه لأن عليه <Money amount={remaining} />.
                </>
              ) : active ? (
                'الزبون الموقوف لا تُسجل له فواتير جديدة، وحسابه القديم يبقى محفوظًا.'
              ) : (
                'الزبون موقوف حاليًا.'
              )}
            </p>
            <Button
              ref={opener}
              variant="secondary"
              className={active && !owes ? 'text-danger!' : ''}
              aria-describedby={helpId}
              disabled={owes}
              busy={busy}
              onClick={ask}
            >
              {active ? 'إيقاف الزبون' : 'تفعيل الزبون'}
            </Button>
          </>
        )}
      </div>
    </div>
  )
}
