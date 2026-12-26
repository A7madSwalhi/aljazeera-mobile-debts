import { useRef, useState } from 'react'
import { flushSync } from 'react-dom'
import { api, ApiError } from '../api/client.ts'
import { Alert } from '../components/Alert.tsx'
import { rowButton } from '../components/button-class.ts'
import { Button } from '../components/Button.tsx'
import { Card } from '../components/Card.tsx'
import { Dialog } from '../components/Dialog.tsx'
import { LedgerTable, type LedgerColumn } from '../components/LedgerTable.tsx'
import { EmptyState, ErrorState, LoadingState } from '../components/states.tsx'
import { Page } from '../layout/Page.tsx'
import { usePermission } from '../permissions.ts'
import { CategoryForm, type Category } from './CategoryForm.tsx'
import { useCategories } from './use-categories.ts'

type Message = { tone: 'ok' | 'warn'; text: string }

/** The categories of the products. One with products can be renamed and not deleted. */
export function CategoriesPage({ title }: { title: string }) {
  const canAdd = usePermission('PRODUCTS:create')
  const canEdit = usePermission('PRODUCTS:edit')
  const { categories, failure, reload } = useCategories()
  const [editing, setEditing] = useState<Category | null>(null)
  const [deleting, setDeleting] = useState<Category | null>(null)
  const [message, setMessage] = useState<Message | null>(null)
  const messageBox = useRef<HTMLDivElement>(null)
  const editButton = useRef<HTMLElement>(null)
  const removing = useRef(false)

  /** At the top of the page, so the focus also brings it into view. */
  function show(next: Message) {
    flushSync(() => setMessage(next))
    messageBox.current?.focus()
  }

  function edit(category: Category, button: HTMLElement) {
    editButton.current = button
    setMessage(null)
    setEditing(category)
  }

  function close() {
    // The focused button disappears with the form
    flushSync(() => setEditing(null))
    editButton.current?.focus()
  }

  async function remove(category: Category) {
    // A ref, because a double click arrives before the state changes
    if (removing.current) return
    removing.current = true
    try {
      await api.delete(`/api/categories/${category.id}`)
      setEditing((current) => (current?.id === category.id ? null : current))
      show({ tone: 'ok', text: `حُذف التصنيف ${category.name}` })
    } catch (error) {
      if (!(error instanceof ApiError)) throw error
      show({ tone: 'warn', text: error.message })
    } finally {
      removing.current = false
      // Also when refused: someone else has added a product or deleted it
      reload()
    }
  }

  function confirm() {
    if (!deleting) return
    // Closed first: the dialog gives the focus back, then the message takes it
    flushSync(() => setDeleting(null))
    void remove(deleting)
  }

  return (
    <Page title={title}>
      {message && (
        <div ref={messageBox} tabIndex={-1} className="outline-none">
          <Alert tone={message.tone}>{message.text}</Alert>
        </div>
      )}
      {(editing ?? canAdd) && (
        <CategoryForm
          key={editing?.id ?? 'new'}
          category={editing ?? undefined}
          onClose={close}
          onSaved={(name) => {
            setEditing(null)
            show({ tone: 'ok', text: `${editing ? 'حُفظ' : 'أُضيف'} التصنيف ${name}` })
            reload()
          }}
        />
      )}
      <Card flush>
        {failure ? (
          <ErrorState message={failure} onRetry={reload} />
        ) : !categories ? (
          <LoadingState />
        ) : categories.length === 0 ? (
          <EmptyState message="لا توجد تصنيفات بعد." />
        ) : (
          <CategoryTable
            categories={categories}
            canEdit={canEdit}
            onEdit={edit}
            onDelete={setDeleting}
          />
        )}
      </Card>
      <p className="text-muted">يُحذف التصنيف فقط إذا لم تكن فيه أي سلعة.</p>
      <Dialog
        open={deleting !== null}
        title={`متأكد من حذف التصنيف ${deleting?.name}؟`}
        closeLabel="لا"
        onClose={() => setDeleting(null)}
        actions={
          <Button variant="danger" onClick={confirm}>
            نعم، احذفه
          </Button>
        }
      >
        <p>لا توجد فيه أي سلعة.</p>
      </Dialog>
    </Page>
  )
}

const columns: LedgerColumn<Category>[] = [
  {
    key: 'name',
    header: 'التصنيف',
    rowHeader: true,
    className: 'tablet:w-[40%]',
    cell: ({ name, card }) => (
      <div className="min-w-0 text-start wrap-anywhere">
        <div>{name}</div>
        {card && <div className="text-sm font-normal text-muted">بطاقات شحن</div>}
      </div>
    ),
  },
  {
    key: 'count',
    header: 'عدد السلع',
    className: 'tabular-nums tablet:w-[24%]',
    cell: ({ productCount }) => productCount,
  },
]

type CategoryTableProps = {
  categories: Category[]
  canEdit: boolean
  onEdit: (category: Category, button: HTMLElement) => void
  onDelete: (category: Category) => void
}

function CategoryTable({ categories, canEdit, onEdit, onDelete }: CategoryTableProps) {
  const actions: LedgerColumn<Category> = {
    key: 'actions',
    header: 'الإجراء',
    cell: (category) => (
      <div className="flex gap-2">
        <Button
          variant="secondary"
          className={rowButton}
          aria-label={`تعديل الاسم: ${category.name}`}
          onClick={(event) => onEdit(category, event.currentTarget)}
        >
          تعديل الاسم
        </Button>
        {category.productCount === 0 && (
          <Button
            variant="secondary"
            className={rowButton}
            aria-label={`حذف ${category.name}`}
            onClick={() => onDelete(category)}
          >
            حذف
          </Button>
        )}
      </div>
    ),
  }
  return (
    <LedgerTable
      caption="التصنيفات"
      columns={canEdit ? [...columns, actions] : columns}
      rows={categories}
      rowKey={(category) => category.id}
    />
  )
}
