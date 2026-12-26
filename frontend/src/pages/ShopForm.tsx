import { useRef, useState, type FormEvent } from 'react'
import { flushSync } from 'react-dom'
import { api, ApiError } from '../api/client.ts'
import { Alert } from '../components/Alert.tsx'
import { Button } from '../components/Button.tsx'
import { Field } from '../components/Field.tsx'
import { normalizePhone } from '../customer-rules.ts'
import {
  checkLateDays,
  checkShopAddress,
  checkShopName,
  checkShopPhone,
} from '../settings-rules.ts'

/** The answer of GET and PUT /api/settings. */
export type Settings = {
  shopName: string
  shopPhone: string | null
  shopAddress: string | null
  lateDays: number
  /** Sent back with a change, so that the server notices a change made since. */
  updatedAt: string
}

const toValues = ({ shopName, shopPhone, shopAddress, lateDays }: Settings) => ({
  shopName,
  shopPhone: shopPhone ?? '',
  shopAddress: shopAddress ?? '',
  lateDays: String(lateDays),
})

type FieldName = keyof ReturnType<typeof toValues>
type Errors = Partial<Record<FieldName, string>>

type ShopFormProps = {
  settings: Settings
  autoFocus: boolean
  /** Something was typed after the last save. */
  onEdit: () => void
  onSaved: () => void
  /** Drops what was typed and shows the settings as they are now. */
  onReload: () => void
}

export function ShopForm({ settings, autoFocus, onEdit, onSaved, onReload }: ShopFormProps) {
  const form = useRef<HTMLFormElement>(null)
  const saving = useRef(false)
  const [updatedAt, setUpdatedAt] = useState(settings.updatedAt)
  const [values, setValues] = useState(() => toValues(settings))
  const [errors, setErrors] = useState<Errors>({})
  const [failure, setFailure] = useState('')
  /** Someone else saved first. Only loading the settings again helps, so it stays. */
  const [outdated, setOutdated] = useState('')
  const [busy, setBusy] = useState(false)

  const field = (name: FieldName) => ({
    value: values[name],
    error: errors[name],
    onChange: (value: string) => {
      setValues((current) => ({ ...current, [name]: value }))
      setErrors((current) => ({ ...current, [name]: undefined }))
      setFailure('')
      onEdit()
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
      shopName: checkShopName(values.shopName),
      shopPhone: checkShopPhone(values.shopPhone),
      shopAddress: checkShopAddress(values.shopAddress),
      lateDays: checkLateDays(values.lateDays),
    }
    setFailure('')
    showErrors(found)
    if (Object.values(found).some(Boolean)) return

    saving.current = true
    setBusy(true)
    try {
      const saved = await api.put<Settings>('/api/settings', {
        shopName: values.shopName.trim(),
        shopPhone: normalizePhone(values.shopPhone) || null,
        shopAddress: values.shopAddress.trim() || null,
        lateDays: values.lateDays.trim(),
        updatedAt,
      })
      setUpdatedAt(saved.updatedAt)
      setOutdated('')
      // Unless the user went on typing while it was being saved
      setValues((current) => (current === values ? toValues(saved) : current))
      onSaved()
    } catch (error) {
      if (!(error instanceof ApiError)) throw error
      if (error.code === 'SETTINGS_CHANGED') {
        setOutdated(error.message)
        return
      }
      showErrors(error.errors)
      // The message of a field is under it already
      if (!Object.keys(error.errors).some((name) => name in values)) setFailure(error.message)
    } finally {
      saving.current = false
      setBusy(false)
    }
  }

  return (
    <form ref={form} noValidate onSubmit={submit} className="flex flex-col gap-5">
      <div className="flex flex-wrap gap-5">
        <Field
          label="اسم المحل"
          className="flex-[1_1_240px]"
          autoFocus={autoFocus}
          {...field('shopName')}
        />
        <Field
          label="هاتف المحل"
          className="flex-[1_1_240px]"
          kind="phone"
          placeholder="0790000000"
          {...field('shopPhone')}
        />
        <Field
          label="العنوان"
          className="flex-[1_1_240px]"
          placeholder="المدينة، الشارع"
          {...field('shopAddress')}
        />
      </div>
      <Field
        label="يظهر الزبون متأخرًا إذا مر عليه دون دفع (يوم)"
        className="[&_input]:max-w-65"
        kind="integer"
        {...field('lateDays')}
      />
      {failure && <Alert tone="danger">{failure}</Alert>}
      {outdated && (
        <Alert tone="warn">
          <p className="mb-3">{outdated}</p>
          <Button variant="secondary" onClick={onReload}>
            عرض الإعدادات الحالية
          </Button>
        </Alert>
      )}
      <Button type="submit" busy={busy} className="self-start">
        حفظ الإعدادات
      </Button>
    </form>
  )
}
