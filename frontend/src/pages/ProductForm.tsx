import { useRef, useState, type FormEvent } from 'react'
import { flushSync } from 'react-dom'
import { Link } from 'react-router'
import { api, ApiError } from '../api/client.ts'
import { Alert } from '../components/Alert.tsx'
import { Button } from '../components/Button.tsx'
import { Card } from '../components/Card.tsx'
import { toAmountText } from '../components/digits.ts'
import { Field } from '../components/Field.tsx'
import { Select } from '../components/Select.tsx'
import { thumbnailUrl } from '../product-photo.ts'
import {
  checkBarcode,
  checkBrand,
  checkFaceValue,
  checkPrice,
  checkProductName,
  normalizeBarcode,
} from '../product-rules.ts'
import { toAmount, toThousandths } from '../thousandths.ts'
import type { Category } from './CategoryForm.tsx'
import { EditConflict, type Difference } from './EditConflict.tsx'
import { PhotoField } from './PhotoField.tsx'

/** A line of GET /api/products. The amounts are text, such as "8.520". */
export type Product = {
  id: number
  name: string
  categoryId: number
  categoryName: string
  brand: string | null
  barcode: string | null
  /** The credit of a recharge card, null for any other product. */
  faceValue: string | null
  defaultPrice: string
  active: boolean
  /** Null without a photo. Another photo has another value. */
  image: string | null
  /** Sent back with an edit, so that the server notices one that was saved since. */
  updatedAt: string
}

/** The answer to a save. */
type Saved = Pick<Product, 'id' | 'updatedAt'>

type FieldName =
  'name' | 'categoryId' | 'defaultPrice' | 'brand' | 'faceValue' | 'barcode' | 'image'
type Errors = Partial<Record<FieldName, string>>

type ProductFormProps = {
  /** Undefined for a new product. */
  product?: Product
  categories: Category[]
  /** The photo needs the permission to edit, also for a new product. */
  canChangePhoto: boolean
  /** Someone else has changed them after they were loaded. */
  onCategoriesChanged: () => void
  /** The product is saved, and the form stays open because of its photo. */
  onSavedWithoutPhoto: () => void
  /** Someone else has changed the product after it was loaded. */
  onOutdated: () => void
  onSaved: (name: string) => void
  onClose: () => void
}

export function ProductForm({
  product,
  categories,
  canChangePhoto,
  onCategoriesChanged,
  onSavedWithoutPhoto,
  onOutdated,
  onSaved,
  onClose,
}: ProductFormProps) {
  const form = useRef<HTMLFormElement>(null)
  const conflictBox = useRef<HTMLDivElement>(null)
  const saving = useRef(false)
  const [values, setValues] = useState(() => toValues(product))
  // After it is saved once, a second try must not add it again, or find its own edit
  const [saved, setSaved] = useState<Saved | undefined>(product)
  const id = saved?.id
  /** Someone else saved first. Saving again replaces what is shown, and nothing newer. */
  const [conflict, setConflict] = useState<{ text: string; current: Product } | null>(null)
  const latest = conflict?.current ?? product
  /** Undefined while it stays as it is, and null to remove it. */
  const [photo, setPhoto] = useState<File | null | undefined>(undefined)
  const [errors, setErrors] = useState<Errors>({})
  const [failure, setFailure] = useState('')
  const [busy, setBusy] = useState(false)
  // Never from the name of the category (BR-24)
  const isCard = categories.some(({ id, card }) => card && String(id) === values.categoryId)
  const losesFaceValue = !isCard && values.categoryId !== '' && Boolean(latest?.faceValue)

  const field = (name: Exclude<FieldName, 'image'>) => ({
    value: values[name],
    error: errors[name],
    onChange: (value: string) => {
      setValues((current) => ({ ...current, [name]: value }))
      setErrors((current) => ({ ...current, [name]: undefined }))
      setFailure('')
    },
  })

  function takeCurrent(current: Product) {
    flushSync(() => {
      setValues(toValues(current))
      setErrors({})
      setFailure('')
    })
    // The button that was pressed may be far from the fields
    form.current?.querySelector('input')?.focus()
  }

  function showErrors(found: Errors) {
    flushSync(() => setErrors(found))
    form.current?.querySelector<HTMLElement>('[aria-invalid]')?.focus()
  }

  async function savePhoto(savedId: number) {
    const path = `/api/products/${savedId}/image` as const
    if (photo) await api.put(path, photo)
    // Removing nothing is allowed, and a product added just now has nothing
    else if (photo === null && id) await api.delete(path)
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    // A ref, because a second Enter arrives before the state changes
    if (saving.current) return
    const found: Errors = {
      name: checkProductName(values.name),
      categoryId: values.categoryId ? undefined : 'اختر التصنيف',
      defaultPrice: checkPrice(values.defaultPrice),
      brand: checkBrand(values.brand),
      faceValue: isCard ? checkFaceValue(values.faceValue) : undefined,
      barcode: checkBarcode(values.barcode),
    }
    setFailure('')
    showErrors(found)
    if (Object.values(found).some(Boolean)) return

    const name = values.name.trim()
    const body = {
      name,
      categoryId: Number(values.categoryId),
      brand: values.brand.trim() || null,
      barcode: normalizeBarcode(values.barcode) || null,
      faceValue: isCard ? values.faceValue : null,
      defaultPrice: values.defaultPrice,
    }
    saving.current = true
    setBusy(true)
    try {
      const next = saved
        ? await api.put<Saved>(`/api/products/${saved.id}`, { ...body, updatedAt: saved.updatedAt })
        : await api.post<Saved>('/api/products', body)
      setSaved(next)
      setConflict(null)
      try {
        await savePhoto(next.id)
      } catch (error) {
        if (!(error instanceof ApiError)) throw error
        onSavedWithoutPhoto()
        showErrors({ image: `حُفظت السلعة دون تغيير الصورة. ${error.message}` })
        return
      }
      onSaved(name)
    } catch (error) {
      if (!(error instanceof ApiError)) throw error
      if (error.code === 'PRODUCT_CHANGED') {
        const current = error.data.current as Product
        flushSync(() => {
          setConflict({ text: error.message, current })
          setSaved(current)
        })
        // Away from the field and the button, so that a second Enter cannot save it unread
        conflictBox.current?.focus()
        onOutdated()
        return
      }
      if (error.errors.categoryId) setValues((current) => ({ ...current, categoryId: '' }))
      // The category was deleted, or it holds cards now
      if (error.errors.categoryId || error.errors.faceValue) onCategoriesChanged()
      showErrors(error.errors)
      // The message of a field is under it already
      if (!Object.keys(error.errors).some((name) => name in values)) setFailure(error.message)
    } finally {
      saving.current = false
      setBusy(false)
    }
  }

  return (
    <Card title={id ? 'تعديل السلعة' : 'سلعة جديدة'}>
      <form ref={form} noValidate onSubmit={submit} className="flex flex-col gap-5">
        <div className="flex flex-wrap gap-5">
          <Field
            className="flex-[2_1_280px]"
            label="اسم السلعة"
            placeholder="مثال: Samsung Galaxy A17"
            autoFocus
            {...field('name')}
          />
          <div className="flex min-w-0 flex-[1_1_220px] flex-col">
            <Select
              label="التصنيف"
              options={[
                { value: '', label: 'اختر التصنيف' },
                ...categories.map(({ id, name }) => ({ value: String(id), label: name })),
              ]}
              hint={losesFaceValue && 'هذا التصنيف ليس لبطاقات الشحن، فتُحذف قيمة الرصيد عند الحفظ.'}
              {...field('categoryId')}
            />
            <Link
              to="/categories"
              className="inline-flex self-start min-h-11 items-center text-green underline underline-offset-5"
            >
              إدارة التصنيفات
            </Link>
          </div>
          <Field
            className="flex-[1_1_160px]"
            label="سعر البيع (د.أ)"
            kind="amount"
            placeholder="0.000"
            {...field('defaultPrice')}
          />
          <Field
            className="flex-[1_1_200px]"
            label="الشركة (اختياري)"
            placeholder="Samsung"
            {...field('brand')}
          />
          {isCard && (
            <Field
              className="flex-[1_1_200px]"
              label="قيمة الرصيد (د.أ)"
              kind="amount"
              placeholder="0.000"
              {...field('faceValue')}
            />
          )}
          {canChangePhoto && (
            <PhotoField
              saved={latest?.image ? thumbnailUrl(latest.id, latest.image) : null}
              photo={photo}
              error={errors.image}
              onChange={(next, error) => {
                setPhoto(next)
                setErrors((current) => ({ ...current, image: error }))
                setFailure('')
              }}
            />
          )}
          <Field
            className="flex-[1_1_200px]"
            label="الباركود (اختياري)"
            dir="ltr"
            {...field('barcode')}
          />
        </div>
        {id && <p className="text-muted">تغيير السعر لا يؤثر على الفواتير السابقة.</p>}
        {conflict && (
          <EditConflict
            ref={conflictBox}
            message={conflict.text}
            differences={differences(conflict.current, values, isCard, categories)}
            onTakeCurrent={() => takeCurrent(conflict.current)}
          />
        )}
        {failure && <Alert tone="danger">{failure}</Alert>}
        <div className="flex flex-wrap items-center gap-3">
          <Button
            type="submit"
            busy={busy}
            onClick={(event) => {
              // The second half of a double click may arrive after the refusal, and would accept it
              if (event.detail > 1) event.preventDefault()
            }}
          >
            {conflict ? 'حفظ ما في النموذج' : 'حفظ السلعة'}
          </Button>
          <Button variant="secondary" busy={busy} onClick={onClose}>
            رجوع
          </Button>
        </div>
      </form>
    </Card>
  )
}

type Values = Record<Exclude<FieldName, 'image'>, string>

const toValues = (product?: Product): Values => ({
  name: product?.name ?? '',
  categoryId: product ? String(product.categoryId) : '',
  defaultPrice: product?.defaultPrice ?? '',
  brand: product?.brand ?? '',
  faceValue: product?.faceValue ?? '',
  barcode: product?.barcode ?? '',
})

function differences(
  current: Product,
  typed: Values,
  isCard: boolean,
  categories: Category[],
): Difference[] {
  const found: Difference[] = []
  function compare(label: string, saved: string | null, mine: string) {
    if (mine === (saved ?? '')) return
    found.push({
      label,
      current: saved && <bdi>{saved}</bdi>,
      typed: mine && <bdi>{mine}</bdi>,
    })
  }
  /** As the server writes it, so that 6 and 6.000 are the same. A mistake stays as typed. */
  function amount(typedAmount: string) {
    const text = toAmountText(typedAmount)
    return /^\d+(\.\d{1,3})?$/.test(text) ? toAmount(toThousandths(text)) : text
  }
  compare('اسم السلعة', current.name, typed.name.trim())
  if (typed.categoryId !== String(current.categoryId))
    compare(
      'التصنيف',
      current.categoryName,
      categories.find(({ id }) => String(id) === typed.categoryId)?.name ?? '',
    )
  compare('سعر البيع', current.defaultPrice, amount(typed.defaultPrice))
  compare('الشركة', current.brand, typed.brand.trim())
  compare('قيمة الرصيد', current.faceValue, isCard ? amount(typed.faceValue) : '')
  compare('الباركود', current.barcode, normalizeBarcode(typed.barcode))
  return found
}
