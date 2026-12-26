import { useRef, useState } from 'react'
import { flushSync } from 'react-dom'
import { Link, useLocation } from 'react-router'
import { api, ApiError } from '../api/client.ts'
import { useAnswer } from '../api/use-answer.ts'
import { Alert } from '../components/Alert.tsx'
import { buttonClass, rowButton } from '../components/button-class.ts'
import { Button } from '../components/Button.tsx'
import { Card } from '../components/Card.tsx'
import { Dialog } from '../components/Dialog.tsx'
import { LedgerTable, type LedgerColumn } from '../components/LedgerTable.tsx'
import { Money } from '../components/Money.tsx'
import { Pagination } from '../components/Pagination.tsx'
import { EmptyState, ErrorState, LoadingState } from '../components/states.tsx'
import { Page } from '../layout/Page.tsx'
import { usePermission } from '../permissions.ts'
import { formatMoment } from '../shop-date.ts'

/** A line of GET /api/invoices/drafts. */
type DraftLine = {
  id: number
  createdBy: { id: number; fullName: string }
  updatedAt: string
  /** Null when none was chosen yet. */
  customerName: string | null
  itemCount: number
  /** Null while a quantity or a price is not complete. */
  total: string | null
}

type DraftList = { items: DraftLine[]; page: number; size: number; total: number }

type Message = { tone: 'ok' | 'warn'; text: string }

const nameOf = ({ customerName }: DraftLine) => customerName ?? 'دون زبون'

/**
 * The invoices that are not finished: those of the user, and all of them for an ADMIN (FR-23).
 * Every visit reads the list, also from this same page: an invoice from before a reload may have
 * just been saved into it.
 */
export function InvoiceDraftsPage() {
  const { key } = useLocation()
  return <InvoiceDrafts key={key} />
}

function InvoiceDrafts() {
  const isAdmin = usePermission('ADMIN')
  const [page, setPage] = useState(0)
  const {
    answer: list,
    failure,
    reload,
  } = useAnswer<DraftList>(`/api/invoices/drafts?page=${page}`)
  const [deleting, setDeleting] = useState<DraftLine | null>(null)
  const [message, setMessage] = useState<Message | null>(null)
  const messageBox = useRef<HTMLDivElement>(null)
  const table = useRef<HTMLDivElement>(null)
  const removing = useRef(false)

  /** At the top of the page, so the focus also brings it into view. */
  function show(next: Message) {
    flushSync(() => setMessage(next))
    messageBox.current?.focus()
  }

  function turnTo(next: number) {
    setPage(next)
    // The buttons are under the list, and the next page is read from its top
    table.current?.scrollIntoView({ block: 'start' })
  }

  async function remove(draft: DraftLine) {
    // A ref, because a double click arrives before the state changes
    if (removing.current) return
    removing.current = true
    try {
      await api.delete(`/api/invoices/drafts/${draft.id}`)
      show({ tone: 'ok', text: `حُذفت المسودة: ${nameOf(draft)}` })
    } catch (error) {
      if (!(error instanceof ApiError)) throw error
      show({ tone: 'warn', text: error.message })
    } finally {
      removing.current = false
      // Also when refused: another tab has deleted it or saved its invoice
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
    <Page
      title="مسودات الفواتير"
      subtitle="فواتير لم تكتمل. المسودة ليست دينًا، ولا تدخل في الرصيد أو التقارير حتى تُحفظ فاتورة."
      action={
        <Link to="/invoices/new" className={buttonClass('primary', 'hover:text-paper')}>
          فاتورة جديدة
        </Link>
      }
    >
      {message && (
        <div ref={messageBox} tabIndex={-1} className="outline-none">
          <Alert tone={message.tone}>{message.text}</Alert>
        </div>
      )}
      <Card flush>
        <div ref={table}>
          {failure ? (
            <ErrorState message={failure.message} onRetry={reload} />
          ) : !list ? (
            <LoadingState />
          ) : list.items.length > 0 ? (
            <LedgerTable
              caption="مسودات الفواتير"
              columns={columns(isAdmin, setDeleting)}
              rows={list.items}
              rowKey={(draft) => draft.id}
            />
          ) : list.total > 0 ? (
            // The last draft of this page was deleted
            <EmptyState
              message="لا توجد مسودات في هذه الصفحة."
              action={
                <Button variant="secondary" onClick={() => turnTo(0)}>
                  الصفحة الأولى
                </Button>
              }
            />
          ) : (
            <EmptyState message="لا توجد مسودات." />
          )}
        </div>
        {!failure && list && list.total > list.size && list.items.length > 0 && (
          <Pagination page={list.page} size={list.size} total={list.total} onChange={turnTo} />
        )}
      </Card>
      <Dialog
        open={deleting !== null}
        title="متأكد من حذف المسودة؟"
        closeLabel="لا"
        onClose={() => setDeleting(null)}
        actions={
          <Button variant="danger" onClick={confirm}>
            نعم، احذفها
          </Button>
        }
      >
        {deleting && (
          <p className="wrap-anywhere">
            <bdi>{nameOf(deleting)}</bdi>، عدد السلع {deleting.itemCount}. لا يمكن إرجاع المسودة بعد
            حذفها.
          </p>
        )}
      </Dialog>
    </Page>
  )
}

function columns(
  isAdmin: boolean,
  onDelete: (draft: DraftLine) => void,
): LedgerColumn<DraftLine>[] {
  const owner: LedgerColumn<DraftLine> = {
    key: 'owner',
    header: 'كتبها',
    cell: ({ createdBy }) => <bdi className="wrap-anywhere">{createdBy.fullName}</bdi>,
  }
  return [
    {
      key: 'customer',
      header: 'الزبون',
      rowHeader: true,
      className: 'tablet:w-[28%] tablet:min-w-32',
      cell: (draft) => (
        <bdi className={`wrap-anywhere ${draft.customerName === null ? 'text-muted' : ''}`}>
          {nameOf(draft)}
        </bdi>
      ),
    },
    {
      key: 'count',
      header: 'عدد السلع',
      className: 'tabular-nums',
      cell: ({ itemCount }) => itemCount,
    },
    {
      key: 'total',
      header: 'المجموع (د.أ)',
      cell: ({ total }) =>
        total === null ? (
          <span className="text-muted">غير مكتمل</span>
        ) : (
          <Money amount={total} currency={false} />
        ),
    },
    {
      key: 'saved',
      header: 'آخر حفظ',
      cell: ({ updatedAt }) => <span className="tabular-nums">{formatMoment(updatedAt)}</span>,
    },
    ...(isAdmin ? [owner] : []),
    {
      key: 'actions',
      header: 'الإجراء',
      cell: (draft) => (
        <div className="flex gap-2">
          <Link
            to={`/invoices/new?draft=${draft.id}`}
            aria-label={`إكمال مسودة ${nameOf(draft)}`}
            className={buttonClass('secondary', rowButton)}
          >
            إكمال
          </Link>
          <Button
            variant="secondary"
            className={rowButton}
            aria-label={`حذف مسودة ${nameOf(draft)}`}
            onClick={() => onDelete(draft)}
          >
            حذف
          </Button>
        </div>
      ),
    },
  ]
}
