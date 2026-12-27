import { useRef, useState, type FormEvent } from 'react'
import { flushSync } from 'react-dom'
import { api, ApiError } from '../api/client.ts'
import { Alert } from '../components/Alert.tsx'
import { Button } from '../components/Button.tsx'
import { Card } from '../components/Card.tsx'
import { toAmountText } from '../components/digits.ts'
import { Field } from '../components/Field.tsx'
import { Phone } from '../components/Phone.tsx'
import { checkAddress, checkCustomerName, checkPhone, normalizePhone } from '../customer-rules.ts'
import { checkOptionalDebt } from '../old-debt-rules.ts'
import { newRequestKey } from '../request-key.ts'
import { todayInShop } from '../shop-date.ts'
import { CustomerStatus } from './CustomerStatus.tsx'
import { EditConflict, type Difference } from './EditConflict.tsx'

/** A line of GET /api/customers. */
export type Customer = {
  id: number
  fullName: string
  phone: string
  address: string | null
  active: boolean
  /** Without voided invoices and old debts. */
  invoiceCount: number
  /** Text, such as "150.000". */
  remaining: string
  /** Sent back with an edit, so that the server notices one that was saved since. */
  updatedAt: string
}

/** The fields of the form as they are saved now, with a refused edit. */
type Current = Pick<Customer, 'fullName' | 'phone' | 'address' | 'updatedAt'>

/** Named as in the errors of the server. */
type FieldName =
  | 'fullName'
  | 'phone'
  | 'address'
  | 'openingBalance.amount'
  | 'openingBalance.date'
  | 'openingBalance.notes'
type Errors = Partial<Record<FieldName, string>>

type CustomerFormProps = {
  /** Undefined for a new customer. */
  customer?: Customer
  /** Offers an old debt to save with a new customer. Only for an ADMIN. */
  withOldDebt?: boolean
  /** As saved. A new customer has its number from the server. */
  onSaved: (customer: Pick<Customer, 'id' | 'fullName' | 'phone'>) => void
  /** The customer was deactivated or activated. A new one has no status to change. */
  onStatusChanged?: () => void
  onStatusRefused?: () => void
  onClose: () => void
}

export function CustomerForm({
  customer,
  withOldDebt = false,
  onSaved,
  onStatusChanged = () => {},
  onStatusRefused = () => {},
  onClose,
}: CustomerFormProps) {
  const form = useRef<HTMLFormElement>(null)
  const warningBox = useRef<HTMLDivElement>(null)
  const conflictBox = useRef<HTMLDivElement>(null)
  const saving = useRef(false)
  // For the old debt. One for the life of the form: an answer that was lost may have been a save
  const [requestKey] = useState(newRequestKey)
  const [values, setValues] = useState({
    fullName: customer?.fullName ?? '',
    phone: customer?.phone ?? '',
    address: customer?.address ?? '',
    'openingBalance.amount': '',
    'openingBalance.date': '',
    'openingBalance.notes': '',
  })
  const [errors, setErrors] = useState<Errors>({})
  const [failure, setFailure] = useState('')
  /** What the server asked about, and its text. Saving again accepts it. */
  const [warning, setWarning] = useState<{ name: string; text: string } | null>(null)
  /** Someone else saved first. Saving again replaces what is shown, and nothing newer. */
  const [conflict, setConflict] = useState<{ text: string; current: Current } | null>(null)
  const [busy, setBusy] = useState(false)

  const field = (name: FieldName) => ({
    className: 'flex-[1_1_240px]',
    value: values[name],
    error: errors[name],
    onChange: (value: string) => {
      setValues((current) => ({ ...current, [name]: value }))
      setErrors((current) => ({ ...current, [name]: undefined }))
      setFailure('')
      // It was about the earlier values
      setWarning(null)
    },
  })

  function takeCurrent({ fullName, phone, address }: Current) {
    flushSync(() => {
      setValues((typed) => ({ ...typed, fullName, phone, address: address ?? '' }))
      setErrors({})
      setFailure('')
      setWarning(null)
    })
    // The button that was pressed may be far from the fields
    form.current?.querySelector('input')?.focus()
  }

  function showErrors(found: Errors) {
    flushSync(() => setErrors(found))
    form.current?.querySelector<HTMLElement>('[aria-invalid]')?.focus()
  }

  async function request(work: () => Promise<void>) {
    // A ref, because a second Enter arrives before the state changes
    if (saving.current) return
    saving.current = true
    setBusy(true)
    try {
      await work()
    } finally {
      saving.current = false
      setBusy(false)
    }
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    if (saving.current) return
    const debtAmount = values['openingBalance.amount']
    const debtDate = values['openingBalance.date']
    const debtNotes = values['openingBalance.notes']
    const debtErrors = checkOptionalDebt(debtAmount, debtDate, debtNotes)
    const found: Errors = {
      fullName: checkCustomerName(values.fullName),
      phone: checkPhone(values.phone),
      address: checkAddress(values.address),
      'openingBalance.amount': debtErrors.amount,
      'openingBalance.date': debtErrors.date,
      'openingBalance.notes': debtErrors.notes,
    }
    setFailure('')
    showErrors(found)
    if (Object.values(found).some(Boolean)) return

    const fullName = values.fullName.trim()
    const body = {
      fullName,
      phone: normalizePhone(values.phone),
      address: values.address.trim() || null,
      confirmed: warning ? [warning.name] : [],
      // Left out of the request without a debt
      openingBalance: debtAmount.trim()
        ? {
            requestKey,
            amount: toAmountText(debtAmount),
            date: debtDate,
            notes: debtNotes.trim() || null,
          }
        : undefined,
    }
    await request(async () => {
      try {
        const details = { fullName, phone: body.phone }
        if (customer) {
          const { updatedAt } = conflict?.current ?? customer
          await api.put(`/api/customers/${customer.id}`, { ...body, updatedAt })
          onSaved({ id: customer.id, ...details })
        } else {
          const { id } = await api.post<{ id: number }>('/api/customers', body)
          onSaved({ id, ...details })
        }
      } catch (error) {
        if (!(error instanceof ApiError)) throw error
        if (error.code === 'CUSTOMER_CHANGED') {
          const current = error.data.current as Current
          flushSync(() => {
            setConflict({ text: error.message, current })
            setWarning(null)
          })
          // As for a warning
          conflictBox.current?.focus()
          return
        }
        if (error.warning) {
          const asked = { name: error.warning, text: error.message }
          flushSync(() => setWarning(asked))
          // Away from the field and the button, so that a second Enter cannot accept it unread
          warningBox.current?.focus()
          return
        }
        showErrors(error.errors)
        // The message of a field is under it already
        if (Object.keys(error.errors).some((name) => name in values)) return
        // Only a request with a key can be sent again safely
        const canRepeat = body.openingBalance && (error.status === 0 || error.status >= 500)
        setFailure(
          canRepeat
            ? `${error.message} قد يكون الزبون ودينه حُفظا قبل الخطأ. احفظ مرة أخرى كما هو، ولن يتكرر شيء.`
            : error.message,
        )
      }
    })
  }

  return (
    <Card title={customer ? 'تعديل بيانات الزبون' : 'زبون جديد'}>
      <form ref={form} noValidate onSubmit={submit} className="flex flex-col gap-5">
        <div className="flex flex-wrap gap-5">
          <Field label="اسم الزبون" autoFocus {...field('fullName')} />
          <Field label="رقم الهاتف" kind="phone" placeholder="0790000000" {...field('phone')} />
          <Field label="العنوان (اختياري)" {...field('address')} />
          {withOldDebt && !customer && (
            <>
              <Field
                label="دين قديم من الدفتر (اختياري)"
                kind="amount"
                placeholder="0.000"
                {...field('openingBalance.amount')}
              />
              <Field
                label="تاريخ الدين القديم"
                type="date"
                max={todayInShop()}
                {...field('openingBalance.date')}
              />
              <Field
                label="ملاحظة (اختياري)"
                placeholder="مثال: صفحة 12 في الدفتر"
                {...field('openingBalance.notes')}
              />
            </>
          )}
        </div>
        {conflict && (
          <EditConflict
            ref={conflictBox}
            message={conflict.text}
            differences={differences(conflict.current, values)}
            onTakeCurrent={() => takeCurrent(conflict.current)}
          />
        )}
        {failure && <Alert tone="danger">{failure}</Alert>}
        {warning && (
          <div ref={warningBox} tabIndex={-1} className="outline-none">
            <Alert tone="warn">{warning.text}</Alert>
          </div>
        )}
        <div className="flex flex-wrap gap-3">
          <Button
            type="submit"
            busy={busy}
            onClick={(event) => {
              // The second half of a double click may arrive after the warning, and would accept it
              if (event.detail > 1) event.preventDefault()
            }}
          >
            {warning ? 'حفظ رغم التكرار' : conflict ? 'حفظ ما في النموذج' : 'حفظ الزبون'}
          </Button>
          <Button variant="secondary" busy={busy} onClick={onClose}>
            رجوع
          </Button>
        </div>
      </form>
      {customer && (
        <CustomerStatus
          customer={customer}
          busy={busy}
          request={request}
          onChanged={onStatusChanged}
          onRefused={onStatusRefused}
        />
      )}
    </Card>
  )
}

function differences(
  current: Current,
  typed: Pick<Record<FieldName, string>, 'fullName' | 'phone' | 'address'>,
): Difference[] {
  const found: Difference[] = []
  const name = typed.fullName.trim()
  const phone = normalizePhone(typed.phone)
  const address = typed.address.trim()
  if (name !== current.fullName)
    found.push({
      label: 'اسم الزبون',
      current: <bdi>{current.fullName}</bdi>,
      typed: name && <bdi>{name}</bdi>,
    })
  if (phone !== current.phone)
    found.push({
      label: 'رقم الهاتف',
      current: <Phone number={current.phone} />,
      typed: phone && <Phone number={phone} />,
    })
  if (address !== (current.address ?? ''))
    found.push({
      label: 'العنوان',
      current: current.address && <bdi>{current.address}</bdi>,
      typed: address && <bdi>{address}</bdi>,
    })
  return found
}
