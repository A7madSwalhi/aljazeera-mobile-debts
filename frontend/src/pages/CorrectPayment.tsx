import { useEffect, useRef, useState, type FormEvent } from 'react'
import { flushSync } from 'react-dom'
import { api, ApiError } from '../api/client.ts'
import { Alert } from '../components/Alert.tsx'
import { Button } from '../components/Button.tsx'
import { Card } from '../components/Card.tsx'
import { toAmountText } from '../components/digits.ts'
import { Field } from '../components/Field.tsx'
import { Money } from '../components/Money.tsx'
import { ErrorState, LoadingState } from '../components/states.tsx'
import {
  acceptanceOf,
  balanceAfter,
  checkCorrectedAmount,
  exceedsRemaining,
  remainingWithout,
  type PaymentPreview,
} from '../payment-rules.ts'
import { newRequestKey } from '../request-key.ts'
import { checkReason, cleanReason } from '../void-reason.ts'
import { PaymentReview } from './PaymentReview.tsx'
import { ALREADY_VOIDED, usePayment, type Payment } from './use-payment.ts'

type CorrectPaymentProps = {
  id: number
  receiptNo: number
  onCorrected: (right: Payment) => void
  /** Voided or corrected meanwhile, so there is nothing to correct any more. */
  onOutdated: (error: ApiError) => void
  onClose: () => void
}

/** The right amount of a wrong payment (UC-08), under the list that it was opened from. */
export function CorrectPayment({ id, receiptNo, ...actions }: CorrectPaymentProps) {
  const { payment, failure, reload } = usePayment(id)
  if (payment && !payment.voided)
    return <CorrectionForm payment={payment} onReload={reload} {...actions} />
  return (
    <Card title={`تصحيح الإيصال R-${receiptNo}`}>
      {payment ? (
        <Alert tone="warn">{ALREADY_VOIDED}</Alert>
      ) : failure ? (
        <ErrorState message={failure.message} onRetry={reload} />
      ) : (
        <LoadingState />
      )}
      <Button variant="secondary" className="mt-4" onClick={actions.onClose}>
        رجوع
      </Button>
    </Card>
  )
}

/** Kept from the review to the save, so that what is saved is what was reviewed. */
type CorrectionRequest = { requestKey: string; amount: string; reason: string }

type Review = { request: CorrectionRequest; preview: PaymentPreview; notice?: string }

type Errors = { amount?: string; reason?: string }

type CorrectionFormProps = Omit<CorrectPaymentProps, 'id' | 'receiptNo'> & {
  payment: Payment
  /** The balance is not what the form shows. */
  onReload: () => void
}

function CorrectionForm({
  payment,
  onReload,
  onCorrected,
  onOutdated,
  onClose,
}: CorrectionFormProps) {
  const form = useRef<HTMLFormElement>(null)
  const sending = useRef(false)
  // One for the life of the form, also after an edit: an answer that was lost may have been a save
  const [requestKey] = useState(newRequestKey)
  const [amount, setAmount] = useState('')
  const [reason, setReason] = useState('')
  const [errors, setErrors] = useState<Errors>({})
  /** Null while the form is shown. */
  const [review, setReview] = useState<Review | null>(null)
  const [failure, setFailure] = useState<ApiError | null>(null)
  const [busy, setBusy] = useState(false)

  const balance = payment.customerBalance ?? '0.000'
  /** The most that may be paid. The server knows better: some payments stay on their invoices. */
  const most = remainingWithout(payment.amount, balance)

  // It opens below the list, which may be out of sight on a phone
  useEffect(() => form.current?.querySelector('input')?.focus(), [])

  function showErrors(found: Errors) {
    flushSync(() => {
      setReview(null)
      setErrors(found)
    })
    form.current?.querySelector<HTMLElement>('[aria-invalid]')?.focus()
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    // A ref, because a second click arrives before the state changes
    if (sending.current) return
    setFailure(null)
    // Another sale may have raised it since the form opened
    if (exceedsRemaining(amount, most)) onReload()
    const found = { amount: checkCorrectedAmount(amount, most), reason: checkReason(reason) }
    showErrors(found)
    if (found.amount || found.reason) return

    sending.current = true
    setBusy(true)
    try {
      const request = {
        requestKey,
        amount: toAmountText(amount),
        reason: cleanReason(reason),
      }
      showReview({
        request,
        preview: await api.post<PaymentPreview>(
          `/api/payments/${payment.id}/correct/preview`,
          request,
        ),
      })
    } catch (error) {
      showRefusal(error)
    } finally {
      sending.current = false
      setBusy(false)
    }
  }

  function showReview(shown: Review) {
    setReview(shown)
    if (shown.preview.balanceBefore !== balance) onReload()
  }

  async function save({ request, preview }: Review) {
    setFailure(null)
    try {
      onCorrected(
        await api.post<Payment>(`/api/payments/${payment.id}/correct`, {
          ...request,
          ...acceptanceOf(preview),
        }),
      )
    } catch (error) {
      // Nothing is saved, and the user decides again on what is true now
      if (error instanceof ApiError && error.data.preview)
        showReview({
          request,
          preview: error.data.preview as PaymentPreview,
          notice: error.message,
        })
      else showRefusal(error)
    }
  }

  function showRefusal(error: unknown) {
    if (!(error instanceof ApiError)) throw error
    const { code, errors: refused } = error
    if (code === 'PAYMENT_ALREADY_VOIDED' || code === 'REQUEST_KEY_USED') onOutdated(error)
    else if (refused.amount || refused.reason) {
      onReload()
      showErrors(refused)
    } else setFailure(error)
  }

  if (review) {
    // Without an answer, or with a broken one, nobody knows whether it was saved
    const isUnknown = failure && (failure.status === 0 || failure.status >= 500)
    return (
      <PaymentReview
        // Another preview is another question, so the focus starts at its top again
        key={JSON.stringify(review.preview)}
        preview={review.preview}
        method={payment.method}
        notice={review.notice}
        correcting={payment}
        onConfirm={() => save(review)}
        onBack={() => {
          setReview(null)
          setFailure(null)
        }}
      >
        {failure && (
          <Alert tone="danger">
            <p>{failure.message}</p>
            {isUnknown && <p>قد يكون التصحيح حُفظ قبل الخطأ. أكّده مرة أخرى كما هو، ولن يتكرر.</p>}
          </Alert>
        )}
      </PaymentReview>
    )
  }

  return (
    <Card title={`تصحيح الإيصال R-${payment.receiptNo}`}>
      <form ref={form} noValidate onSubmit={submit} className="flex flex-col gap-5">
        <p className="-mt-3 text-muted">
          قيمته <Money amount={payment.amount} className="font-bold text-ink" />. يُلغى الإيصال
          القديم ويُسجل البديل معًا، ويبقى الاثنان ظاهرين.
        </p>
        <div className="flex flex-wrap items-start gap-5">
          <Field
            className="flex-[1_1_220px]"
            label="المبلغ الصحيح (د.أ)"
            kind="amount"
            placeholder="0.000"
            value={amount}
            error={
              errors.amount ??
              (exceedsRemaining(amount, most) ? checkCorrectedAmount(amount, most) : undefined)
            }
            onChange={(value) => {
              setAmount(value)
              setErrors((current) => ({ ...current, amount: undefined }))
            }}
          />
          <Field
            className="flex-[2_1_320px]"
            label="سبب التصحيح"
            placeholder="مثال: خطأ في إدخال المبلغ"
            value={reason}
            error={errors.reason}
            onChange={(value) => {
              setReason(value)
              setErrors((current) => ({ ...current, reason: undefined }))
            }}
          />
        </div>
        <p className="text-lg">
          الرصيد الآن <Money amount={balance} className="font-bold" />، وبعد التصحيح{' '}
          {checkCorrectedAmount(amount, most) ? (
            '…'
          ) : (
            <Money amount={balanceAfter(amount, most)} className="font-bold" />
          )}
        </p>
        {failure && <Alert tone="danger">{failure.message}</Alert>}
        <div className="flex flex-wrap gap-3">
          <Button type="submit" busy={busy}>
            مراجعة التصحيح
          </Button>
          <Button variant="secondary" busy={busy} onClick={onClose}>
            رجوع
          </Button>
        </div>
      </form>
    </Card>
  )
}
