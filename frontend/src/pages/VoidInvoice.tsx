import { useRef, useState } from 'react'
import { flushSync } from 'react-dom'
import { api, ApiError } from '../api/client.ts'
import { Alert } from '../components/Alert.tsx'
import { Button } from '../components/Button.tsx'
import { Dialog } from '../components/Dialog.tsx'
import { Field } from '../components/Field.tsx'
import { Money } from '../components/Money.tsx'
import { checkReason, cleanReason } from '../void-reason.ts'

type VoidInvoiceProps = {
  invoice: { id: number; customerName: string; totalAmount: string }
  /** With its number, such as "الفاتورة 1042". */
  name: string
  /** What the customer owes now, or null for a user who may not see it. */
  onVoided: (customerBalance: string | null) => void
  /** The invoice is not as the page shows it: paid or voided meanwhile. */
  onOutdated: (error: ApiError) => void
  onClose: () => void
}

/** The question before voiding, with its reason. */
export function VoidInvoice({ invoice, name, onVoided, onOutdated, onClose }: VoidInvoiceProps) {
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
      const { customerBalance } = await api.post<{ customerBalance: string | null }>(
        `/api/invoices/${invoice.id}/void`,
        { reason: cleanReason(reason) },
      )
      onVoided(customerBalance)
    } catch (thrown) {
      if (!(thrown instanceof ApiError)) throw thrown
      if (thrown.code === 'INVOICE_HAS_PAYMENTS' || thrown.code === 'INVOICE_ALREADY_VOIDED')
        onOutdated(thrown)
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
      title={`إلغاء ${name}؟`}
      // While it is saving nobody can say any more that nothing changed
      onClose={() => !saving.current && onClose()}
      actions={
        <Button variant="danger" busy={busy} onClick={() => void confirm()}>
          نعم، تأكيد الإلغاء
        </Button>
      }
    >
      <p className="wrap-anywhere">
        ينقص دين <bdi>{invoice.customerName}</bdi> بقيمة{' '}
        <Money amount={invoice.totalAmount} className="font-bold" />. تبقى محفوظة كملغاة مع السبب،
        ولا يمكن التراجع عن الإلغاء.
      </p>
      <div ref={box}>
        <Field
          label="سبب الإلغاء"
          placeholder="مثال: خطأ في السعر"
          value={reason}
          error={error}
          onChange={(value) => {
            setReason(value)
            setError(undefined)
          }}
        />
      </div>
      {failure && <Alert tone="danger">{failure}</Alert>}
    </Dialog>
  )
}
