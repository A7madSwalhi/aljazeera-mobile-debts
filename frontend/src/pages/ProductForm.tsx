import { useRef, useState, type FormEvent } from 'react'
import { flushSync } from 'react-dom'
import { Link } from 'react-router'
import { api, ApiError } from '../api/client.ts'
import { Alert } from '../components/Alert.tsx'
import { Button } from '../components/Button.tsx'
import { Card } from '../components/Card.tsx'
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
import type { Category } from './CategoryForm.tsx'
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
}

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
  onSaved: (name: string) => void
  onClose: () => void
}

export function ProductForm({
  product,
  categories,
  canChangePhoto,
  onCategoriesChanged,
  onSavedWithoutPhoto,
  onSaved,
  onClose,
}: ProductFormProps) {
  const form = useRef<HTMLFormElement>(null)
  const saving = useRef(false)
  const [values, setValues] = useState({
    name: product?.name ?? '',
    categoryId: product ? String(product.categoryId) : '',
    defaultPrice: product?.defaultPrice ?? '',
    brand: product?.brand ?? '',
    faceValue: product?.faceValue ?? '',
    barcode: product?.barcode ?? '',
  })
  // After it is saved once, a second try must not add it again
  const [id, setId] = useState(product?.id)
  /** Undefined while it stays as it is, and null to remove it. */
  const [photo, setPhoto] = useState<File | null | undefined>(undefined)
  const [errors, setErrors] = useState<Errors>({})
  const [failure, setFailure] = useState('')
  const [busy, setBusy] = useState(false)
  // Never from the name of the category (BR-24)
  const isCard = categories.some(({ id, card }) => card && String(id) === values.categoryId)
  const losesFaceValue = !isCard && values.categoryId !== '' && Boolean(product?.faceValue)

  const field = (name: Exclude<FieldName, 'image'>) => ({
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
      let savedId = id
      if (savedId) await api.put(`/api/products/${savedId}`, body)
      else savedId = (await api.post<{ id: number }>('/api/products', body)).id
      setId(savedId)
      try {
        await savePhoto(savedId)
      } catch (error) {
        if (!(error instanceof ApiError)) throw error
        onSavedWithoutPhoto()
        showErrors({ image: `حُفظت السلعة دون تغيير الصورة. ${error.message}` })
        return
      }
      onSaved(name)
    } catch (error) {
      if (!(error instanceof ApiError)) throw error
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
              saved={product?.image ? thumbnailUrl(product.id, product.image) : null}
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
        {failure && <Alert tone="danger">{failure}</Alert>}
        <div className="flex flex-wrap items-center gap-3">
          <Button type="submit" busy={busy}>
            حفظ السلعة
          </Button>
          <Button variant="secondary" busy={busy} onClick={onClose}>
            رجوع
          </Button>
        </div>
      </form>
    </Card>
  )
}
