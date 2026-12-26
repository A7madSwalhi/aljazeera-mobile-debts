import { useRef, useState, type FormEvent } from 'react'
import { flushSync } from 'react-dom'
import { api, ApiError } from '../api/client.ts'
import { Alert } from '../components/Alert.tsx'
import { Button } from '../components/Button.tsx'
import { Card } from '../components/Card.tsx'
import { toAmountText } from '../components/digits.ts'
import { Field } from '../components/Field.tsx'
import { checkDebtAmount, checkDebtDate, checkDebtNotes } from '../old-debt-rules.ts'
import { newRequestKey } from '../request-key.ts'
import { todayInShop } from '../shop-date.ts'

type FieldName = 'amount' | 'date' | 'notes'
type Errors = Partial<Record<FieldName, string>>

type OldDebtFormProps = {
  customer: { id: number; fullName: string }
  /** The amount as the server saved it, such as "40.000", and the date as YYYY-MM-DD. */
  onSaved: (debt: { amount: string; date: string }) => void
  onClose: () => void
}

/**
 * An old debt from the notebook for a saved customer, by an ADMIN only. It knows nothing of the
 * page around it, because its place is the account of the customer (S-30).
 */
export function OldDebtForm({ customer, onSaved, onClose }: OldDebtFormProps) {
  const form = useRef<HTMLFormElement>(null)
  const saving = useRef(false)
  // One for the life of the form, also after an edit: an answer that was lost may have been a save
  const [requestKey] = useState(newRequestKey)
  const [values, setValues] = useState({ amount: '', date: '', notes: '' })
  const [errors, setErrors] = useState<Errors>({})
  const [failure, setFailure] = useState('')
  const [busy, setBusy] = useState(false)

  const field = (name: FieldName) => ({
    value: values[name],
    error: errors[name],
    onChange: (value: string) => {
      setValues((current) => ({ ...current, [name]: value }))
      setErrors((current) => ({ ...current, [name]: undefined }))
      setFailure('')
    },
  })

  function showErrors(found: Errors) {
    flushSync(() => setErrors(found))
    form.current?.querySelector<HTMLElement>('[aria-invalid]')?.focus()
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    // A ref, because a second Enter arrives before the state changes
    if (saving.current) return
    const found: Errors = {
      amount: checkDebtAmount(values.amount),
      date: checkDebtDate(values.date),
      notes: checkDebtNotes(values.notes),
    }
    setFailure('')
    showErrors(found)
    if (Object.values(found).some(Boolean)) return

    saving.current = true
    setBusy(true)
    try {
      const { totalAmount } = await api.post<{ totalAmount: string }>(
        `/api/customers/${customer.id}/opening-balances`,
        {
          requestKey,
          amount: toAmountText(values.amount),
          date: values.date,
          notes: values.notes.trim() || null,
        },
      )
      onSaved({ amount: totalAmount, date: values.date })
    } catch (error) {
      if (!(error instanceof ApiError)) throw error
      showErrors(error.errors)
      // The message of a field is under it already
      if (!Object.keys(error.errors).some((name) => name in values)) {
        // Without an answer, or with a broken one, nobody knows whether the debt was saved
        const isUnknown = error.status === 0 || error.status >= 500
        setFailure(
          isUnknown
            ? `${error.message} قد يكون الدين حُفظ قبل الخطأ. احفظه مرة أخرى كما هو، ولن يتكرر.`
            : error.message,
        )
      }
    } finally {
      saving.current = false
      setBusy(false)
    }
  }

  return (
    <Card title="دين قديم من الدفتر">
      <form ref={form} noValidate onSubmit={submit} className="flex flex-col gap-5">
        <p className="wrap-anywhere">
          الزبون: <bdi className="font-semibold">{customer.fullName}</bdi>
        </p>
        <div className="flex flex-wrap gap-5">
          <Field
            label="المبلغ المتبقي (د.أ)"
            kind="amount"
            placeholder="0.000"
            autoFocus
            className="flex-[1_1_200px]"
            {...field('amount')}
          />
          <Field
            label="تاريخ الدين"
            type="date"
            max={todayInShop()}
            className="flex-[1_1_200px]"
            {...field('date')}
          />
          <Field
            label="ملاحظة (اختياري)"
            placeholder="مثال: صفحة 12 في الدفتر"
            className="flex-[2_1_260px]"
            {...field('notes')}
          />
        </div>
        {failure && <Alert tone="danger">{failure}</Alert>}
        <div className="flex flex-wrap gap-3">
          <Button type="submit" busy={busy}>
            حفظ الدين القديم
          </Button>
          <Button variant="secondary" busy={busy} onClick={onClose}>
            رجوع
          </Button>
        </div>
      </form>
    </Card>
  )
}
