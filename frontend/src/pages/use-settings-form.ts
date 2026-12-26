import { useRef, useState, type FormEvent } from 'react'
import { flushSync } from 'react-dom'
import { api, ApiError } from '../api/client.ts'

/** The answer of GET and PUT /api/settings. */
export type Settings = {
  shopName: string
  shopPhone: string | null
  shopAddress: string | null
  lateDays: number
  /** Such as 23:00, in the time of the shop. */
  backupTime: string
  /** How many days keep their automatic copies. */
  backupKeep: number
  /** Sent back with a change, so that the server notices a change made since. */
  updatedAt: string
}

/** What a card of the settings needs from the page. */
export type SettingsFormProps = {
  settings: Settings
  autoFocus: boolean
  /** Something was typed after the last save. */
  onEdit: () => void
  onSaved: (settings: Settings) => void
  /** Drops what was typed and shows the settings as they are now. */
  onReload: () => void
}

type Options<Values> = Pick<SettingsFormProps, 'settings' | 'onEdit' | 'onSaved'> & {
  toValues: (settings: Settings) => Values
  check: (values: Values) => Partial<Record<keyof Values, string>>
  /** The fields of this form as they are sent. */
  toChange: (values: Values) => Record<string, string | null>
}

/**
 * A form with some of the settings. The server takes all of them together, so the others are sent
 * as they were last saved, and what is typed in another form stays there.
 */
export function useSettingsForm<Values extends Record<string, string>>({
  settings,
  onEdit,
  onSaved,
  toValues,
  check,
  toChange,
}: Options<Values>) {
  const form = useRef<HTMLFormElement>(null)
  const saving = useRef(false)
  const [values, setValues] = useState(() => toValues(settings))
  const [errors, setErrors] = useState<Partial<Record<keyof Values, string>>>({})
  const [failure, setFailure] = useState('')
  /** Someone else saved first. Only loading the settings again helps, so it stays. */
  const [outdated, setOutdated] = useState('')
  const [busy, setBusy] = useState(false)

  const field = (name: keyof Values & string) => ({
    value: values[name]!,
    error: errors[name],
    onChange: (value: string) => {
      setValues((current) => ({ ...current, [name]: value }))
      setErrors((current) => ({ ...current, [name]: undefined }))
      setFailure('')
      onEdit()
    },
  })

  function showErrors(found: Partial<Record<keyof Values, string>>) {
    flushSync(() => setErrors(found))
    form.current?.querySelector<HTMLElement>('[aria-invalid]')?.focus()
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    // A ref, because a second Enter arrives before the state changes
    if (saving.current) return
    const found = check(values)
    setFailure('')
    showErrors(found)
    if (Object.values(found).some(Boolean)) return

    saving.current = true
    setBusy(true)
    try {
      const saved = await api.put<Settings>('/api/settings', { ...settings, ...toChange(values) })
      setOutdated('')
      // Unless the user went on typing while it was being saved
      setValues((current) => (current === values ? toValues(saved) : current))
      onSaved(saved)
    } catch (error) {
      if (!(error instanceof ApiError)) throw error
      if (error.code === 'SETTINGS_CHANGED') {
        setOutdated(error.message)
        return
      }
      showErrors(error.errors as Partial<Record<keyof Values, string>>)
      // The message of a field is under it already
      if (!Object.keys(error.errors).some((name) => name in values)) setFailure(error.message)
    } finally {
      saving.current = false
      setBusy(false)
    }
  }

  return { form: { ref: form, noValidate: true, onSubmit: submit }, field, failure, outdated, busy }
}
