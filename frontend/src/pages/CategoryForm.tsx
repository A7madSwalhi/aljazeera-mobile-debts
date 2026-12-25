import { useId, useRef, useState, type FormEvent } from 'react'
import { flushSync } from 'react-dom'
import { api, ApiError } from '../api/client.ts'
import { Alert } from '../components/Alert.tsx'
import { Button } from '../components/Button.tsx'
import { Card } from '../components/Card.tsx'
import { Checkbox } from '../components/Checkbox.tsx'
import { Field } from '../components/Field.tsx'

/** A line of GET /api/categories. */
export type Category = {
  id: number
  name: string
  /** Its products are recharge cards, which need a face value (BR-24). */
  card: boolean
  /** Active or not. */
  productCount: number
}

const MAX_NAME = 100

/** The server checks the same in CategoryService. */
function checkName(name: string) {
  if (!name) return 'اكتب اسم التصنيف'
  return name.length > MAX_NAME ? 'الاسم 100 حرف على الأكثر' : ''
}

type CategoryFormProps = {
  /** Undefined for a new category. */
  category?: Category
  onSaved: (name: string) => void
  onClose: () => void
}

export function CategoryForm({ category, onSaved, onClose }: CategoryFormProps) {
  const form = useRef<HTMLFormElement>(null)
  const saving = useRef(false)
  const helpId = useId()
  const [name, setName] = useState(category?.name ?? '')
  const [card, setCard] = useState(category?.card ?? false)
  const [error, setError] = useState('')
  const [failure, setFailure] = useState('')
  const [busy, setBusy] = useState(false)
  const cardIsFixed = category !== undefined && category.productCount > 0

  function showError(message: string) {
    flushSync(() => setError(message))
    form.current?.querySelector<HTMLElement>('[aria-invalid]')?.focus()
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    // A ref, because a second Enter arrives before the state changes
    if (saving.current) return
    const body = { name: name.trim(), card }
    const wrong = checkName(body.name)
    setFailure('')
    showError(wrong)
    if (wrong) return

    saving.current = true
    setBusy(true)
    try {
      await (category
        ? api.put(`/api/categories/${category.id}`, body)
        : api.post('/api/categories', body))
      setName('')
      setCard(false)
      onSaved(body.name)
    } catch (error) {
      if (!(error instanceof ApiError)) throw error
      if (error.errors.name) showError(error.errors.name)
      else setFailure(error.message)
    } finally {
      saving.current = false
      setBusy(false)
    }
  }

  return (
    <Card>
      <form ref={form} noValidate onSubmit={submit} className="flex flex-col gap-3">
        <div className="flex flex-wrap items-start gap-x-6 gap-y-3">
          <Field
            className="flex-[1_1_200px]"
            label={category ? 'الاسم الجديد للتصنيف' : 'تصنيف جديد'}
            placeholder="مثال: شواحن"
            autoFocus={category !== undefined}
            value={name}
            error={error}
            onChange={(value) => {
              setName(value)
              setError('')
              setFailure('')
            }}
          />
          {/* Beside the input and not beside its label, which is one line and a gap of 6px */}
          <div className="flex flex-wrap items-center gap-x-6 gap-y-3 tablet:mt-[calc(1lh+6px)]">
            <Checkbox
              label="تصنيف بطاقات شحن"
              checked={card}
              disabled={cardIsFixed}
              aria-describedby={helpId}
              onChange={(checked) => {
                setCard(checked)
                setFailure('')
              }}
            />
            <div className="flex flex-wrap gap-3">
              <Button type="submit" busy={busy}>
                {category ? 'حفظ الاسم' : 'إضافة تصنيف'}
              </Button>
              {category && (
                <Button variant="secondary" busy={busy} onClick={onClose}>
                  رجوع
                </Button>
              )}
            </div>
          </div>
        </div>
        <p id={helpId} className="text-sm text-muted">
          {cardIsFixed
            ? 'لا يتغير خيار بطاقات الشحن لأن في التصنيف سلعًا.'
            : 'سلع بطاقات الشحن لها قيمة رصيد. لا يتغير هذا الخيار بعد إضافة سلع إلى التصنيف.'}
        </p>
        {failure && <Alert tone="danger">{failure}</Alert>}
      </form>
    </Card>
  )
}
