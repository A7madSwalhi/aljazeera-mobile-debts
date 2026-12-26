import { useRef, useState, type FormEvent } from 'react'
import { flushSync } from 'react-dom'
import { api, ApiError } from '../api/client.ts'
import { Alert } from '../components/Alert.tsx'
import { Button } from '../components/Button.tsx'
import { Card } from '../components/Card.tsx'
import { Field } from '../components/Field.tsx'
import { checkAddress, checkCustomerName, checkPhone, normalizePhone } from '../customer-rules.ts'
import { CustomerStatus } from './CustomerStatus.tsx'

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
}

type FieldName = 'fullName' | 'phone' | 'address'
type Errors = Partial<Record<FieldName, string>>

type CustomerFormProps = {
  /** Undefined for a new customer. */
  customer?: Customer
  /** As saved. A new customer has its number from the server. */
  onSaved: (customer: Customer) => void
  /** The customer was deactivated or activated. A new one has no status to change. */
  onStatusChanged?: () => void
  onStatusRefused?: () => void
  onClose: () => void
}

export function CustomerForm({
  customer,
  onSaved,
  onStatusChanged = () => {},
  onStatusRefused = () => {},
  onClose,
}: CustomerFormProps) {
  const form = useRef<HTMLFormElement>(null)
  const warningBox = useRef<HTMLDivElement>(null)
  const saving = useRef(false)
  const [values, setValues] = useState({
    fullName: customer?.fullName ?? '',
    phone: customer?.phone ?? '',
    address: customer?.address ?? '',
  })
  const [errors, setErrors] = useState<Errors>({})
  const [failure, setFailure] = useState('')
  /** What the server asked about, and its text. Saving again accepts it. */
  const [warning, setWarning] = useState<{ name: string; text: string } | null>(null)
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
    const found: Errors = {
      fullName: checkCustomerName(values.fullName),
      phone: checkPhone(values.phone),
      address: checkAddress(values.address),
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
    }
    await request(async () => {
      try {
        const details = { fullName, phone: body.phone, address: body.address }
        if (customer) {
          await api.put(`/api/customers/${customer.id}`, body)
          onSaved({ ...customer, ...details })
        } else {
          const { id } = await api.post<{ id: number }>('/api/customers', body)
          onSaved({ id, ...details, active: true, invoiceCount: 0, remaining: '0.000' })
        }
      } catch (error) {
        if (!(error instanceof ApiError)) throw error
        if (error.warning) {
          const asked = { name: error.warning, text: error.message }
          flushSync(() => setWarning(asked))
          // Away from the field and the button, so that a second Enter cannot accept it unread
          warningBox.current?.focus()
          return
        }
        showErrors(error.errors)
        // The message of a field is under it already
        if (!Object.keys(error.errors).some((name) => name in values)) setFailure(error.message)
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
        </div>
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
            {warning ? 'حفظ رغم التكرار' : 'حفظ الزبون'}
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
