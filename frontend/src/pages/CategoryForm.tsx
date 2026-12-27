import { useId, useRef, useState, type FormEvent } from 'react'
import { flushSync } from 'react-dom'
import { api, ApiError } from '../api/client.ts'
import { Alert } from '../components/Alert.tsx'
import { Button } from '../components/Button.tsx'
import { Card } from '../components/Card.tsx'
import { Checkbox } from '../components/Checkbox.tsx'
import { Field } from '../components/Field.tsx'
import { EditConflict, type Difference } from './EditConflict.tsx'

/** A line of GET /api/categories. */
export type Category = {
  id: number
  name: string
  /** Its products are recharge cards, which need a face value (BR-24). */
  card: boolean
  /** Active or not. */
  productCount: number
  /** Sent back with an edit, so that the server notices one that was saved since. */
  updatedAt: string
}

/** As saved now, with a refused edit. */
type Current = Pick<Category, 'name' | 'card' | 'updatedAt'>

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
  const conflictBox = useRef<HTMLDivElement>(null)
  const saving = useRef(false)
  const helpId = useId()
  const [name, setName] = useState(category?.name ?? '')
  const [card, setCard] = useState(category?.card ?? false)
  const [error, setError] = useState('')
  const [failure, setFailure] = useState('')
  /** Someone else saved first. Saving again replaces what is shown, and nothing newer. */
  const [conflict, setConflict] = useState<{ text: string; current: Current } | null>(null)
  const [busy, setBusy] = useState(false)
  const cardIsFixed = category !== undefined && category.productCount > 0

  function showError(message: string) {
    flushSync(() => setError(message))
    form.current?.querySelector<HTMLElement>('[aria-invalid]')?.focus()
  }

  function takeCurrent(current: Current) {
    flushSync(() => {
      setName(current.name)
      setCard(current.card)
      setError('')
      setFailure('')
    })
    // The button that was pressed may be far from the fields
    form.current?.querySelector('input')?.focus()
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
        ? api.put(`/api/categories/${category.id}`, {
            ...body,
            updatedAt: (conflict?.current ?? category).updatedAt,
          })
        : api.post('/api/categories', body))
      setName('')
      setCard(false)
      onSaved(body.name)
    } catch (error) {
      if (!(error instanceof ApiError)) throw error
      if (error.code === 'CATEGORY_CHANGED') {
        const current = error.data.current as Current
        flushSync(() => setConflict({ text: error.message, current }))
        // Away from the field and the button, so that a second Enter cannot accept it unread
        conflictBox.current?.focus()
        return
      }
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
              <Button
                type="submit"
                busy={busy}
                onClick={(event) => {
                  // The second half of a double click may arrive after the refusal, and would accept it
                  if (event.detail > 1) event.preventDefault()
                }}
              >
                {conflict ? 'حفظ ما في النموذج' : category ? 'حفظ الاسم' : 'إضافة تصنيف'}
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
        {conflict && (
          <EditConflict
            ref={conflictBox}
            message={conflict.text}
            differences={differences(conflict.current, name.trim(), card)}
            onTakeCurrent={() => takeCurrent(conflict.current)}
          />
        )}
        {failure && <Alert tone="danger">{failure}</Alert>}
      </form>
    </Card>
  )
}

function differences(current: Current, name: string, card: boolean): Difference[] {
  const found: Difference[] = []
  const yesOrNo = (value: boolean) => (value ? 'نعم' : 'لا')
  if (name !== current.name)
    found.push({
      label: 'اسم التصنيف',
      current: <bdi>{current.name}</bdi>,
      typed: name && <bdi>{name}</bdi>,
    })
  if (card !== current.card)
    found.push({
      label: 'تصنيف بطاقات شحن',
      current: yesOrNo(current.card),
      typed: yesOrNo(card),
    })
  return found
}
