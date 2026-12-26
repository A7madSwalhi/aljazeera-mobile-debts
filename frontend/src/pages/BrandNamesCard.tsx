import { useEffect, useRef, useState, type FormEvent } from 'react'
import { flushSync } from 'react-dom'
import { api, ApiError } from '../api/client.ts'
import { checkBrandNames, type BrandNames } from '../brand-names.ts'
import { Button } from '../components/Button.tsx'
import { Card } from '../components/Card.tsx'
import { Field } from '../components/Field.tsx'
import { EmptyState, ErrorState, LoadingState } from '../components/states.tsx'
import { SettingsFormFeedback } from './SettingsFormFeedback.tsx'

type BrandNamesCardProps = {
  /** Something was typed after the last save. */
  onEdit: () => void
  onSaved: () => void
}

/** The other names that find the products of each brand (FR-24). */
export function BrandNamesCard({ onEdit, onSaved }: BrandNamesCardProps) {
  const [brands, setBrands] = useState<BrandNames[] | null>(null)
  const [failure, setFailure] = useState('')
  const [loads, setLoads] = useState(0)

  useEffect(() => {
    const request = new AbortController()
    api.get<BrandNames[]>('/api/brand-names', request.signal).then(setBrands, (error: unknown) => {
      if (request.signal.aborted) return
      setFailure(error instanceof ApiError ? error.message : String(error))
    })
    return () => request.abort()
  }, [loads])

  function reload() {
    setBrands(null)
    setFailure('')
    setLoads((count) => count + 1)
  }

  return (
    <Card title="أسماء الشركات">
      {failure ? (
        <ErrorState message={failure} onRetry={reload} />
      ) : !brands ? (
        <LoadingState />
      ) : brands.length === 0 ? (
        <EmptyState message="لا توجد شركات بعد. تظهر الشركة هنا عند إضافة أول سلعة لها." />
      ) : (
        <BrandNamesForm
          brands={brands}
          // The button that asked for them is gone
          autoFocus={loads > 0}
          onEdit={onEdit}
          onReload={reload}
          onSaved={(saved) => {
            setBrands(saved)
            onSaved()
          }}
        />
      )}
    </Card>
  )
}

type BrandNamesFormProps = {
  brands: BrandNames[]
  autoFocus: boolean
  onEdit: () => void
  onReload: () => void
  onSaved: (brands: BrandNames[]) => void
}

function BrandNamesForm({ brands, autoFocus, onEdit, onReload, onSaved }: BrandNamesFormProps) {
  const form = useRef<HTMLFormElement>(null)
  const saving = useRef(false)
  /** What was typed and is not saved yet, by brand. */
  const [typed, setTyped] = useState<ReadonlyMap<string, string>>(new Map())
  const [errors, setErrors] = useState<ReadonlyMap<string, string>>(new Map())
  const [failure, setFailure] = useState('')
  /** Someone else saved first. Only loading the names again helps, so it stays. */
  const [outdated, setOutdated] = useState('')
  const [busy, setBusy] = useState(false)

  function change(brand: string, names: string) {
    setTyped((current) => new Map(current).set(brand, names))
    setErrors((current) => new Map([...current].filter(([name]) => name !== brand)))
    setFailure('')
    onEdit()
  }

  function showErrors(found: ReadonlyMap<string, string>) {
    flushSync(() => setErrors(found))
    form.current?.querySelector<HTMLElement>('[aria-invalid]')?.focus()
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    // A ref, because a second Enter arrives before the state changes
    if (saving.current) return
    const changes = brands.flatMap(({ brand, names, version }) => {
      const text = typed.get(brand) ?? names
      return text === names ? [] : [{ brand, names: text, version }]
    })
    const found = changes.flatMap(({ brand, names }) => {
      const problem = checkBrandNames(names)
      return problem ? [[brand, problem] as const] : []
    })
    setFailure('')
    showErrors(new Map(found))
    if (found.length > 0) return

    saving.current = true
    setBusy(true)
    try {
      const saved = await api.put<BrandNames[]>('/api/brand-names', { brands: changes })
      setOutdated('')
      // What the user went on typing while it was being saved stays
      setTyped(
        (current) => new Map([...current].filter(([name, text]) => typed.get(name) !== text)),
      )
      onSaved(saved)
    } catch (error) {
      if (!(error instanceof ApiError)) throw error
      if (error.code === 'BRAND_NAMES_CHANGED') {
        setOutdated(error.message)
        return
      }
      const refused = changes.flatMap(({ brand }, index) => {
        const problem = error.errors[`brands[${index}].names`]
        return problem ? [[brand, problem] as const] : []
      })
      showErrors(new Map(refused))
      // The message of a field is under it already
      if (refused.length === 0) setFailure(error.message)
    } finally {
      saving.current = false
      setBusy(false)
    }
  }

  return (
    <form ref={form} noValidate onSubmit={submit} className="flex flex-col gap-5">
      <p className="text-muted">
        اكتب الأسماء التي يبحث بها الموظفون عن سلع كل شركة، وافصل بينها بفاصلة. مثال: إذا كتبت أمام
        Samsung «سامسونج، جالكسي» فالبحث بأي منهما يجد سلعها. «أبل» و«ابل» اسم واحد في البحث، فيكفي
        أحدهما. الشركة الجديدة تظهر هنا وحدها عند إضافة أول سلعة لها، والخانة الفارغة تعني البحث
        باسم الشركة فقط.
      </p>
      <div className="grid gap-5 tablet:grid-cols-2 desktop:grid-cols-3">
        {brands.map(({ brand, names, used }, index) => (
          <Field
            key={brand}
            label={brand}
            className="[&_label]:wrap-anywhere"
            autoFocus={autoFocus && index === 0}
            hint={used ? undefined : 'لا توجد سلع بهذه الشركة الآن. الأسماء محفوظة إذا عادت.'}
            error={errors.get(brand)}
            value={typed.get(brand) ?? names}
            onChange={(text) => change(brand, text)}
          />
        ))}
      </div>
      <SettingsFormFeedback
        failure={failure}
        outdated={outdated}
        reloadLabel="عرض الأسماء الحالية"
        onReload={onReload}
      />
      <Button type="submit" busy={busy} className="self-start">
        حفظ أسماء الشركات
      </Button>
    </form>
  )
}
