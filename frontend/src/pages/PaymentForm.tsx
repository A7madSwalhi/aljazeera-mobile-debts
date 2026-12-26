import { useRef, useState, type FormEvent } from 'react'
import { flushSync } from 'react-dom'
import { api, ApiError } from '../api/client.ts'
import { Alert } from '../components/Alert.tsx'
import { Button } from '../components/Button.tsx'
import { Card } from '../components/Card.tsx'
import { toAmountText } from '../components/digits.ts'
import { Field } from '../components/Field.tsx'
import { Money } from '../components/Money.tsx'
import { PaymentMethods } from '../components/PaymentMethods.tsx'
import type { PaymentMethod } from '../payment-methods.ts'
import {
  acceptanceOf,
  balanceAfter,
  checkPaymentAmount,
  checkPaymentDate,
  distribute,
  exceedsRemaining,
  totalRemaining,
  type OpenInvoice,
  type PaymentPreview,
} from '../payment-rules.ts'
import { usePermission } from '../permissions.ts'
import { newRequestKey } from '../request-key.ts'
import { formatDate, todayInShop } from '../shop-date.ts'
import { PaymentInvoices } from './PaymentInvoices.tsx'
import { PaymentReview } from './PaymentReview.tsx'

const NONE_CHOSEN = 'اختر فاتورة واحدة على الأقل'

/** The answer of GET /api/payments/customers/{id}. */
export type PayingCustomer = {
  id: number
  fullName: string
  /** What the customer owes, such as "150.000". */
  remaining: string
  /** The oldest first. Null for a user who may not see invoices, and so cannot choose any. */
  invoices: OpenInvoice[] | null
}

/** The part of the receipt that this page shows. */
export type SavedPayment = {
  id: number
  receiptNo: number
  amount: string
  /** What the customer owes after it. */
  customerBalance: string
}

/** Named as in the request. */
type Errors = { amount?: string; paidAt?: string; invoiceIds?: string }

/** Kept from the review to the save, so that what is saved is what was reviewed. */
type PaymentRequest = {
  requestKey: string
  customerId: number
  amount: string
  method: PaymentMethod
  paidAt: string | null
  invoiceIds: number[] | null
}

type Review = { request: PaymentRequest; preview: PaymentPreview; notice?: string }

type PaymentFormProps = {
  customer: PayingCustomer
  /** The invoice that the page was opened from. It is the only one chosen, if it is still open. */
  invoiceId: string | null
  onSaved: (payment: SavedPayment) => void
  /** What remains is not what the page shows. */
  onOutdated: () => void
  /** Empties the form, for another payment with another request key. */
  onRestart: () => void
}

/**
 * What the customer pays now, and the review of it. The amount is always sent as it is in the
 * field, so a balance that changed meanwhile never changes what is paid: the server takes that
 * amount or refuses it. It saves only the numbers of the review, or answers with the new ones.
 */
export function PaymentForm({
  customer,
  invoiceId,
  onSaved,
  onOutdated,
  onRestart,
}: PaymentFormProps) {
  const isAdmin = usePermission('ADMIN')
  const form = useRef<HTMLFormElement>(null)
  const sending = useRef(false)
  // One for the life of the form, also after an edit: an answer that was lost may have been a save
  const [requestKey] = useState(newRequestKey)
  const [amount, setAmount] = useState('')
  const [method, setMethod] = useState<PaymentMethod>('CASH')
  /** Null until it is changed: today, also when the form stays open over midnight. */
  const [date, setDate] = useState<string | null>(null)
  /**
   * Null for the oldest first. From an invoice that is not open any more nothing is chosen, so that
   * the money does not go to another one unnoticed.
   */
  const [chosenIds, setChosenIds] = useState<number[] | null>(() =>
    invoiceId === null || !customer.invoices
      ? null
      : customer.invoices.map(({ id }) => id).filter((id) => String(id) === invoiceId),
  )
  const [errors, setErrors] = useState<Errors>({})
  /** Null while the form is shown. */
  const [review, setReview] = useState<Review | null>(null)
  const [failure, setFailure] = useState<ApiError | null>(null)
  const [busy, setBusy] = useState(false)

  const { remaining, invoices } = customer
  // Without those that were paid or voided since they were chosen
  const chosen = chosenIds && (invoices?.filter(({ id }) => chosenIds.includes(id)) ?? [])
  const hasNoneChosen = chosen?.length === 0
  const isLimited = chosen !== null && !hasNoneChosen
  /** The most that may be paid. With nothing chosen that is the problem, and not the amount. */
  const payable = isLimited ? totalRemaining(chosen) : remaining
  const today = todayInShop()

  function editAmount(typed: string) {
    setAmount(typed)
    setErrors((current) => ({ ...current, amount: undefined }))
  }

  function choose(ids: number[] | null) {
    setChosenIds(ids)
    setErrors((current) => ({ ...current, amount: undefined, invoiceIds: undefined }))
  }

  function payInFull() {
    if (hasNoneChosen) showErrors({ ...errors, invoiceIds: NONE_CHOSEN })
    else editAmount(payable)
  }

  function showErrors(found: Errors) {
    flushSync(() => {
      setReview(null)
      setErrors(found)
    })
    form.current?.querySelector<HTMLElement>('[aria-invalid]')?.focus()
  }

  function checkTypedDate() {
    // A half-typed date reads as empty
    const input = form.current?.querySelector<HTMLInputElement>('input[type=date]')
    return checkPaymentDate(input?.validity.badInput ? '' : (date ?? today), today)
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    // A ref, because a second click arrives before the state changes
    if (sending.current) return
    setFailure(null)
    const isTooMuch = exceedsRemaining(amount, payable)
    // Another sale may have raised it since the page opened. The message follows the new one
    if (isTooMuch) onOutdated()
    const found: Errors = {
      amount: isTooMuch ? undefined : checkPaymentAmount(amount, payable),
      paidAt: checkTypedDate(),
      invoiceIds: hasNoneChosen ? NONE_CHOSEN : undefined,
    }
    showErrors(found)
    if (isTooMuch || Object.values(found).some(Boolean)) return

    sending.current = true
    setBusy(true)
    try {
      const request = {
        requestKey,
        customerId: customer.id,
        amount: toAmountText(amount),
        method,
        paidAt: date,
        invoiceIds: chosen && chosen.map(({ id }) => id),
      }
      showReview({
        request,
        preview: await api.post<PaymentPreview>('/api/payments/preview', request),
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
    // Beside the title of the page
    if (shown.preview.balanceBefore !== remaining) onOutdated()
  }

  async function save({ request, preview }: Review) {
    setFailure(null)
    try {
      onSaved(
        await api.post<SavedPayment>('/api/payments', { ...request, ...acceptanceOf(preview) }),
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
    const { amount: amountError, paidAt, invoiceIds } = error.errors
    if (error.code === 'AMOUNT_EXCEEDS_BALANCE' || invoiceIds) onOutdated()
    if (amountError || paidAt || invoiceIds) showErrors(error.errors)
    else setFailure(error)
  }

  function backToForm() {
    setReview(null)
    setFailure(null)
  }

  if (review) {
    return (
      <PaymentReview
        // Another preview is another question, so the focus starts at its top again
        key={JSON.stringify(review.preview)}
        preview={review.preview}
        method={review.request.method}
        notice={review.notice}
        onConfirm={() => save(review)}
        onBack={backToForm}
      >
        {failure && <SendFailure error={failure} isSave onRestart={onRestart} />}
      </PaymentReview>
    )
  }

  const after = (
    <div className="flex flex-wrap items-center justify-between gap-3 px-4 py-3.5">
      <span className="font-semibold">الرصيد بعد الدفعة</span>
      <Money
        amount={hasNoneChosen ? remaining : balanceAfter(amount, remaining, payable)}
        className="text-xl font-bold"
      />
    </div>
  )

  return (
    <Card>
      <form ref={form} noValidate onSubmit={submit} className="flex flex-col gap-6">
        <Field
          label="المبلغ المدفوع (د.أ)"
          kind="amount"
          large
          autoFocus
          placeholder="0.000"
          value={amount}
          onChange={editAmount}
          error={
            errors.amount ??
            (exceedsRemaining(amount, payable) && checkPaymentAmount(amount, payable, isLimited))
          }
          action={
            <Button
              variant="secondary"
              className="min-h-16! border-green! text-lg! text-green!"
              onClick={payInFull}
            >
              سداد كامل
            </Button>
          }
        />
        <PaymentMethods value={method} onChange={setMethod} />
        {isAdmin ? (
          <Field
            label="تاريخ الدفعة"
            type="date"
            max={today}
            value={date ?? today}
            error={errors.paidAt}
            onChange={(value) => {
              setDate(value)
              setErrors((current) => ({ ...current, paidAt: undefined }))
            }}
          />
        ) : (
          <div>
            <div className="font-semibold">تاريخ الدفعة</div>
            <div className="tabular-nums">{formatDate(today)}، اليوم</div>
            <div className="text-sm text-muted">
              تسجيل دفعة بتاريخ سابق متاح لصاحب الصلاحية الكاملة فقط.
            </div>
          </div>
        )}
        {invoices ? (
          <div className="flex flex-col gap-2 border-t border-line pt-5">
            <PaymentInvoices
              invoices={invoices}
              chosenIds={chosenIds}
              shares={distribute(amount, chosen ?? invoices)}
              error={errors.invoiceIds}
              onChange={choose}
            >
              {after}
            </PaymentInvoices>
          </div>
        ) : (
          <div className="border border-line">{after}</div>
        )}
        {failure && <SendFailure error={failure} onRestart={onRestart} />}
        <Button type="submit" busy={busy} className="min-h-13! text-lg!">
          مراجعة الدفعة
        </Button>
      </form>
    </Card>
  )
}

type SendFailureProps = {
  error: ApiError
  /** Not of the review, which saves nothing. */
  isSave?: boolean
  onRestart: () => void
}

function SendFailure({ error, isSave = false, onRestart }: SendFailureProps) {
  // Without an answer, or with a broken one, nobody knows whether the payment was saved
  const isUnknown = isSave && (error.status === 0 || error.status >= 500)
  return (
    <Alert tone="danger">
      <p>{error.errors.customerId ?? error.message}</p>
      {isUnknown && <p>قد تكون الدفعة حُفظت قبل الخطأ. احفظها مرة أخرى كما هي، ولن تتكرر.</p>}
      {error.code === 'REQUEST_KEY_USED' && (
        <Button variant="secondary" className="mt-3" onClick={onRestart}>
          بدء دفعة جديدة
        </Button>
      )}
    </Alert>
  )
}
