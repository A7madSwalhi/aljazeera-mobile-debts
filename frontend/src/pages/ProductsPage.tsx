import { useEffect, useRef, useState } from 'react'
import { flushSync } from 'react-dom'
import { api, ApiError } from '../api/client.ts'
import { ActiveStatus } from '../components/ActiveStatus.tsx'
import { Alert } from '../components/Alert.tsx'
import { rowButton } from '../components/button-class.ts'
import { Button } from '../components/Button.tsx'
import { Card } from '../components/Card.tsx'
import { Field } from '../components/Field.tsx'
import { LedgerTable, type LedgerColumn } from '../components/LedgerTable.tsx'
import { Money } from '../components/Money.tsx'
import { Pagination } from '../components/Pagination.tsx'
import { ProductPhoto } from '../components/ProductPhoto.tsx'
import { Select } from '../components/Select.tsx'
import { EmptyState, ErrorState, LoadingState } from '../components/states.tsx'
import { Page } from '../layout/Page.tsx'
import { usePermission } from '../permissions.ts'
import { ProductForm, type Product } from './ProductForm.tsx'
import { useCategories } from './use-categories.ts'

/** After the last key, so that a word is one request. */
const SEARCH_DELAY = 300

type Message = { tone: 'ok' | 'warn'; text: string }
/** As in the address of GET /api/products. Empty means all. */
type Filters = { q: string; categoryId: string; brand: string; active: string }

const noFilters: Filters = { q: '', categoryId: '', brand: '', active: '' }

/** Finding, adding, editing and stopping products. */
export function ProductsPage({ title }: { title: string }) {
  const canAdd = usePermission('PRODUCTS:create')
  const canEdit = usePermission('PRODUCTS:edit')
  const { list, failure, search, openPage, reload } = useProducts()
  const { categories, failure: categoriesFailure, reload: reloadCategories } = useCategories()
  const [filters, setFilters] = useState(noFilters)
  const [editing, setEditing] = useState<Product | 'new' | null>(null)
  const [message, setMessage] = useState<Message | null>(null)
  const messageBox = useRef<HTMLDivElement>(null)
  const addButton = useRef<HTMLButtonElement>(null)
  const opener = useRef<Element | null>(null)
  const table = useRef<HTMLDivElement>(null)
  const typing = useRef<ReturnType<typeof setTimeout>>(undefined)
  const changing = useRef(false)

  useEffect(() => () => clearTimeout(typing.current), [])

  function filter(change: Partial<Filters>, delay = 0) {
    const next = { ...filters, ...change }
    setFilters(next)
    clearTimeout(typing.current)
    if (delay) typing.current = setTimeout(() => search(next), delay)
    else search(next)
  }

  /** At the top of the page, so the focus also brings it into view. */
  function show(next: Message) {
    flushSync(() => setMessage(next))
    messageBox.current?.focus()
  }

  function open(product: Product | 'new') {
    opener.current = document.activeElement
    setMessage(null)
    // Another user may have added one
    reloadCategories()
    setEditing(product)
  }

  function close() {
    flushSync(() => setEditing(null))
    // The add button was replaced by the form, and the button of a row is still there
    const back = opener.current?.isConnected ? opener.current : addButton.current
    if (back instanceof HTMLElement) back.focus()
  }

  function saved(name: string) {
    const isNew = editing === 'new'
    setEditing(null)
    show({ tone: 'ok', text: `${isNew ? 'أُضيفت' : 'حُفظ تعديل'} ${name}` })
    // After an edit the place in the list stays, to go on with the next price
    if (isNew) filter(noFilters)
    else reload()
  }

  async function toggle(product: Product) {
    // A ref, because a double click arrives before the state changes
    if (changing.current) return
    changing.current = true
    try {
      await api.post(`/api/products/${product.id}/status`, { active: !product.active })
      show({ tone: 'ok', text: `${product.active ? 'أُوقفت' : 'فُعّلت'} ${product.name}` })
      reload()
    } catch (error) {
      if (!(error instanceof ApiError)) throw error
      show({ tone: 'warn', text: error.message })
    } finally {
      changing.current = false
    }
  }

  return (
    <Page
      title={title}
      action={
        canAdd &&
        !editing && (
          <Button ref={addButton} onClick={() => open('new')}>
            إضافة سلعة
          </Button>
        )
      }
    >
      {message && (
        <div ref={messageBox} tabIndex={-1} className="outline-none">
          <Alert tone={message.tone}>{message.text}</Alert>
        </div>
      )}
      {editing &&
        (categories ? (
          <ProductForm
            key={editing === 'new' ? 'new' : editing.id}
            product={editing === 'new' ? undefined : editing}
            categories={categories}
            canChangePhoto={canEdit}
            onCategoriesChanged={reloadCategories}
            onSavedWithoutPhoto={reload}
            onOutdated={reload}
            onClose={close}
            onSaved={saved}
          />
        ) : (
          <Card>
            {categoriesFailure ? (
              <ErrorState message={categoriesFailure} onRetry={reloadCategories} />
            ) : (
              <LoadingState />
            )}
          </Card>
        ))}
      <p className="text-muted">
        أسعار السلع المضافة مسبقًا مع النظام تقديرية. راجع سعر السلعة وعدّله قبل بيعها.
      </p>
      <Card flush>
        <div className="flex flex-wrap items-center gap-3 border-b border-line px-5 py-4">
          <Field
            className="flex-[3_1_260px]"
            label="بحث في السلع"
            hideLabel
            type="search"
            placeholder="ابحث بالاسم أو الشركة أو الباركود"
            value={filters.q}
            onChange={(q) => filter({ q }, SEARCH_DELAY)}
          />
          <Select
            className="flex-[1_1_190px]"
            label="فلترة حسب التصنيف"
            hideLabel
            options={[
              { value: '', label: 'كل التصنيفات' },
              ...(categories ?? []).map(({ id, name }) => ({ value: String(id), label: name })),
            ]}
            value={filters.categoryId}
            onChange={(categoryId) => filter({ categoryId })}
          />
          <Select
            className="flex-[1_1_130px]"
            label="فلترة حسب الشركة"
            hideLabel
            options={[
              { value: '', label: 'كل الشركات' },
              ...(list?.brands ?? []).map((brand) => ({ value: brand, label: brand })),
            ]}
            value={filters.brand}
            onChange={(brand) => filter({ brand })}
          />
          <Select
            className="flex-[1_1_130px]"
            label="فلترة حسب الحالة"
            hideLabel
            options={[
              { value: '', label: 'كل الحالات' },
              { value: 'true', label: 'متاحة' },
              { value: 'false', label: 'موقوفة' },
            ]}
            value={filters.active}
            onChange={(active) => filter({ active })}
          />
        </div>
        <p role="status" className="sr-only">
          {/* With more pages, the pagination says it */}
          {list && list.total <= list.size && `عدد النتائج: ${list.total}`}
        </p>
        <div ref={table}>
          {failure ? (
            <ErrorState message={failure} onRetry={reload} />
          ) : !list ? (
            <LoadingState />
          ) : (
            <>
              {list.items.length > 0 ? (
                <ProductTable
                  products={list.items}
                  canEdit={canEdit}
                  onEdit={open}
                  onToggle={toggle}
                />
              ) : (
                <EmptyState message="لا توجد سلعة مطابقة." />
              )}
              {list.total > list.size && (
                <Pagination
                  page={list.page}
                  size={list.size}
                  total={list.total}
                  onChange={(page) => {
                    openPage(page)
                    // The buttons are under the list, and the next page is read from its top
                    table.current?.scrollIntoView({ block: 'start' })
                  }}
                />
              )}
            </>
          )}
        </div>
      </Card>
    </Page>
  )
}

type ProductList = {
  items: Product[]
  page: number
  size: number
  total: number
  /** Every brand in use, whatever the filters. */
  brands: string[]
}

function useProducts() {
  const [list, setList] = useState<ProductList | null>(null)
  const [failure, setFailure] = useState('')
  const [query, setQuery] = useState({ filters: noFilters, page: 0 })

  useEffect(() => {
    const request = new AbortController()
    const parameters = new URLSearchParams({ ...query.filters, page: String(query.page) })
    api.get<ProductList>(`/api/products?${parameters}`, request.signal).then(
      (answer) => {
        // The last product of the last page has left the filter
        if (answer.items.length === 0 && answer.total > 0) {
          setQuery({ ...query, page: Math.ceil(answer.total / answer.size) - 1 })
          return
        }
        setList(answer)
        setFailure('')
      },
      (error: unknown) => {
        if (request.signal.aborted) return
        setFailure(error instanceof ApiError ? error.message : String(error))
      },
    )
    // A newer list is on its way, or the page is closed
    return () => request.abort()
  }, [query])

  return {
    list,
    failure,
    search: (filters: Filters) => setQuery({ filters, page: 0 }),
    openPage: (page: number) => setQuery((current) => ({ ...current, page })),
    reload: () => setQuery((current) => ({ ...current })),
  }
}

const columns: LedgerColumn<Product>[] = [
  {
    key: 'product',
    header: 'السلعة',
    rowHeader: true,
    className: 'tablet:w-[36%]',
    cell: ({ id, name, image, faceValue }) => (
      <div className="flex min-w-0 items-center gap-3.5">
        <ProductPhoto id={id} image={image} card={faceValue !== null} />
        <bdi className="min-w-0 text-start wrap-anywhere">{name}</bdi>
      </div>
    ),
  },
  {
    key: 'category',
    header: 'التصنيف',
    className: 'tablet:w-[18%]',
    cell: ({ categoryName }) => categoryName,
  },
  {
    key: 'price',
    header: 'السعر (د.أ)',
    cell: ({ defaultPrice, faceValue }) => (
      <div>
        <Money amount={defaultPrice} currency={false} className="font-bold" />
        {faceValue && (
          <div className="text-sm whitespace-nowrap text-muted">
            رصيد <Money amount={faceValue} currency={false} />
          </div>
        )}
      </div>
    ),
  },
  {
    key: 'status',
    header: 'الحالة',
    cell: ({ active }) => <ActiveStatus active={active} labels={['متاحة', 'موقوفة']} />,
  },
]

type ProductTableProps = {
  products: Product[]
  /** Without it the column of the buttons is left out. */
  canEdit: boolean
  onEdit: (product: Product) => void
  onToggle: (product: Product) => void
}

function ProductTable({ products, canEdit, onEdit, onToggle }: ProductTableProps) {
  const actions: LedgerColumn<Product> = {
    key: 'actions',
    header: 'الإجراء',
    cell: (product) => (
      <div className="flex gap-2">
        <Button
          variant="secondary"
          className={rowButton}
          aria-label={`تعديل ${product.name}`}
          onClick={() => onEdit(product)}
        >
          تعديل
        </Button>
        <Button
          variant="secondary"
          className={rowButton}
          aria-label={`${product.active ? 'إيقاف' : 'تفعيل'} ${product.name}`}
          onClick={() => onToggle(product)}
        >
          {product.active ? 'إيقاف' : 'تفعيل'}
        </Button>
      </div>
    ),
  }
  return (
    <LedgerTable
      caption="السلع"
      columns={canEdit ? [...columns, actions] : columns}
      rows={products}
      rowKey={(product) => product.id}
    />
  )
}
