import { useEffect, useRef, useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import { api, ApiError } from '../api/client.ts'
import { Badge } from '../components/Badge.tsx'
import { buttonClass } from '../components/button-class.ts'
import { Button } from '../components/Button.tsx'
import { Card } from '../components/Card.tsx'
import { CustomerLink } from '../components/CustomerLink.tsx'
import { Field } from '../components/Field.tsx'
import { LedgerTable, type LedgerColumn } from '../components/LedgerTable.tsx'
import { Money } from '../components/Money.tsx'
import { Pagination } from '../components/Pagination.tsx'
import { Select } from '../components/Select.tsx'
import { EmptyState, ErrorState, LoadingState } from '../components/states.tsx'
import {
  invoiceStatuses,
  isFiltered,
  noFilters,
  readFilters,
  readPage,
  toAddress,
  type InvoiceFilters,
} from '../invoice-filters.ts'
import { isOldDebt, statusWords, type InvoiceStatus } from '../invoice-words.ts'
import { Page } from '../layout/Page.tsx'
import { useLeaving } from '../leaving.ts'
import { usePermission } from '../permissions.ts'
import { changePeriod, choices } from '../report-filters.ts'
import { formatDate, todayInShop } from '../shop-date.ts'

/** After the last key, so that a word or a year is one request. */
const TYPING_DELAY = 300

/** A line of GET /api/invoices. Everything is computed by the server. */
type InvoiceLine = {
  id: number
  invoiceNo: number
  type: 'SALE' | 'OPENING_BALANCE'
  status: InvoiceStatus
  customerId: number
  customerName: string
  invoiceDate: string
  totalAmount: string
  /** Null for a voided invoice, as `remaining` is. */
  paid: string | null
  remaining: string | null
  /** The invoice that corrected this voided one. */
  replacementNo: number | null
}

type InvoiceList = { items: InvoiceLine[]; page: number; size: number; total: number }

/** All the invoices and old debts, found by number, customer or amount (FR-22). */
export function InvoicesPage({ title }: { title: string }) {
  const canSeeCustomers = usePermission('CUSTOMERS:view')
  const canCreate = usePermission('INVOICES:create')
  const { filters, asked, change, openPage } = useAddress()
  const { list, failure, reload } = useInvoices(asked)
  const searchField = useRef<HTMLInputElement>(null)
  const table = useRef<HTMLDivElement>(null)

  function clear() {
    change(noFilters)
    // The button is about to disappear
    searchField.current?.focus()
  }

  function turnTo(page: number) {
    openPage(page)
    // The buttons are under the list, and the next page is read from its top
    table.current?.scrollIntoView({ block: 'start' })
  }

  return (
    <Page
      title={title}
      action={
        canCreate && (
          <div className="flex flex-wrap gap-3">
            <Link to="/invoices/new" className={buttonClass('primary', 'hover:text-paper')}>
              فاتورة جديدة
            </Link>
            <Link to="/invoices/drafts" className={buttonClass('secondary')}>
              المسودات
            </Link>
          </div>
        )
      }
    >
      <Card flush>
        <div className="flex flex-wrap items-start gap-3 border-b border-line px-5 py-4">
          <Field
            ref={searchField}
            className="basis-full"
            label="بحث"
            type="search"
            // The server does not look at the phones for the others
            placeholder={
              canSeeCustomers
                ? 'رقم الفاتورة أو اسم الزبون أو هاتفه أو المبلغ'
                : 'رقم الفاتورة أو اسم الزبون أو المبلغ'
            }
            value={filters.q}
            onChange={(q) => change({ q }, TYPING_DELAY)}
          />
          <Select
            className="flex-[1_1_170px] tablet:max-w-42.5"
            label="الحالة"
            options={[{ value: '', label: 'كل الحالات' }, ...invoiceStatuses]}
            value={filters.status}
            onChange={(status) => change({ status })}
          />
          <Select
            className="flex-[1_1_150px] tablet:max-w-37.5"
            label="الفترة"
            options={choices.period}
            value={filters.period}
            onChange={(period) => change(changePeriod(filters, period))}
          />
          {filters.period === 'BETWEEN' && (
            <>
              <Field
                className="flex-[1_1_150px] tablet:max-w-45"
                label="من"
                type="date"
                max={todayInShop()}
                error={failure?.errors.from}
                value={filters.from}
                onChange={(from) => change({ from }, TYPING_DELAY)}
              />
              <Field
                className="flex-[1_1_150px] tablet:max-w-45"
                label="إلى"
                type="date"
                max={todayInShop()}
                error={failure?.errors.to}
                value={filters.to}
                onChange={(to) => change({ to }, TYPING_DELAY)}
              />
            </>
          )}
          {isFiltered(filters) && (
            <Button variant="secondary" className="self-end px-4!" onClick={clear}>
              مسح البحث والفلاتر
            </Button>
          )}
        </div>
        <div ref={table}>
          {failure ? (
            <ErrorState
              message={failure.message}
              // The same wrong period would be refused again
              onRetry={failure.status === 422 ? undefined : reload}
            />
          ) : !list ? (
            <LoadingState />
          ) : (
            <>
              {list.items.length > 0 ? (
                <LedgerTable
                  caption="الفواتير"
                  columns={columns}
                  rows={list.items}
                  rowKey={(invoice) => invoice.id}
                />
              ) : list.total > 0 ? (
                // An old address, after the list became shorter
                <EmptyState
                  message="لا توجد فواتير في هذه الصفحة."
                  action={
                    <Button variant="secondary" onClick={() => turnTo(0)}>
                      الصفحة الأولى
                    </Button>
                  }
                />
              ) : (
                <EmptyState
                  message={
                    isFiltered(filters)
                      ? 'لا توجد فاتورة مطابقة. جرّب رقمًا أو اسمًا آخر، أو امسح الفلاتر.'
                      : 'لا توجد فواتير بعد.'
                  }
                />
              )}
              {/* No page to turn from after the last one */}
              {(list.items.length > 0 || list.total === 0) && (
                <Pagination
                  page={list.page}
                  size={list.size}
                  total={list.total}
                  summary={`عدد النتائج: ${list.total}، صفحة ${list.page + 1} من ${Math.max(1, Math.ceil(list.total / list.size))}`}
                  onChange={turnTo}
                />
              )}
            </>
          )}
        </div>
      </Card>
    </Page>
  )
}

/**
 * The address holds the search, so that the way back from an invoice shows the same list. Each
 * change replaces it: the back button leaves the page and does not undo letters.
 */
function useAddress() {
  const [address, setAddress] = useSearchParams()
  const asked = toAddress(readFilters(address), readPage(address)).toString()
  const [filters, setFilters] = useState(() => readFilters(address))
  const [seen, setSeen] = useState(asked)
  /** The last address that the fields asked for. It may still be on its way. */
  const [own, setOwn] = useState(asked)
  const typing = useRef<ReturnType<typeof setTimeout>>(undefined)

  // Another address did not come from the fields, as with the back button or the menu
  if (asked !== seen) {
    setSeen(asked)
    if (asked !== own) setFilters(readFilters(address))
  }
  useEffect(() => {
    if (asked !== own) clearTimeout(typing.current)
  }, [asked, own])
  useEffect(() => () => clearTimeout(typing.current), [])
  const leaving = useLeaving()
  useEffect(() => {
    if (leaving) clearTimeout(typing.current)
  }, [leaving])

  function open(next: InvoiceFilters, page = 0) {
    const target = toAddress(next, page)
    setOwn(toAddress(readFilters(target), page).toString())
    setAddress(target, { replace: true, preventScrollReset: true })
  }

  return {
    filters,
    asked,
    change(part: Partial<InvoiceFilters>, delay = 0) {
      const next = { ...filters, ...part }
      setFilters(next)
      clearTimeout(typing.current)
      if (delay) typing.current = setTimeout(() => open(next), delay)
      else open(next)
    },
    openPage: (page: number) => open(readFilters(address), page),
  }
}

/** The list of one address. */
function useInvoices(asked: string) {
  const [answer, setAnswer] = useState<{ list: InvoiceList; asked: string } | null>(null)
  const [failure, setFailure] = useState<ApiError | null>(null)
  const [attempt, setAttempt] = useState(0)

  useEffect(() => {
    const request = new AbortController()
    const address = new URLSearchParams(asked)
    const parameters = toAddress(readFilters(address))
    parameters.set('page', String(readPage(address)))
    api.get<InvoiceList>(`/api/invoices?${parameters}`, request.signal).then(
      (list) => {
        // It may have arrived just before it was cancelled
        if (request.signal.aborted) return
        setAnswer({ list, asked })
        setFailure(null)
      },
      (error: unknown) => {
        if (request.signal.aborted) return
        setFailure(error instanceof ApiError ? error : new ApiError(0, String(error)))
      },
    )
    // A newer list is on its way, or the page is closed
    return () => request.abort()
  }, [asked, attempt])

  return {
    list: answer?.list,
    failure,
    reload: () => setAttempt((current) => current + 1),
  }
}

// ---- table

const isVoided = ({ status }: InvoiceLine) => status === 'VOIDED'

const columns: LedgerColumn<InvoiceLine>[] = [
  {
    key: 'number',
    header: 'الرقم',
    rowHeader: true,
    cell: (invoice) => (
      <div className="text-start">
        <Link
          to={`/invoices/${invoice.id}`}
          // The status says to a screen reader what the line means
          className={`inline-flex min-h-11 min-w-11 items-center tabular-nums ${isVoided(invoice) ? 'text-muted line-through' : ''}`}
        >
          {invoice.invoiceNo}
        </Link>
        {isOldDebt(invoice) && (
          <span className="block text-sm font-semibold text-muted">دين قديم</span>
        )}
      </div>
    ),
  },
  {
    key: 'date',
    header: 'التاريخ',
    cell: ({ invoiceDate }) => <span className="tabular-nums">{formatDate(invoiceDate)}</span>,
  },
  {
    key: 'customer',
    header: 'الزبون',
    // Without a least width a long name has one word in a line on a tablet
    className: 'font-semibold tablet:w-[24%] tablet:min-w-32',
    cell: ({ customerId, customerName }) => <CustomerLink id={customerId} name={customerName} />,
  },
  {
    key: 'total',
    header: 'المجموع (د.أ)',
    cell: (invoice) => (
      <Money
        amount={invoice.totalAmount}
        currency={false}
        className={isVoided(invoice) ? 'text-muted' : ''}
      />
    ),
  },
  {
    key: 'paid',
    header: 'المدفوع (د.أ)',
    // An invoice with a payment cannot be voided (BR-06), so nothing is paid on a voided one
    cell: ({ paid }) => (
      <Money
        amount={paid ?? '0.000'}
        currency={false}
        className={paid === null ? 'text-muted' : ''}
      />
    ),
  },
  {
    key: 'remaining',
    header: 'المتبقي (د.أ)',
    cell: ({ remaining }) =>
      remaining === null ? (
        <span className="font-bold whitespace-nowrap text-muted">لا يُحسب</span>
      ) : (
        <Money amount={remaining} currency={false} className="font-bold" />
      ),
  },
  {
    key: 'status',
    header: 'الحالة',
    cell: (invoice) => {
      const { tone, word } = statusWords(invoice)
      return (
        <div className="flex flex-col items-end gap-1 tablet:items-start">
          <Badge tone={tone}>{word}</Badge>
          {invoice.replacementNo !== null && (
            <span className="text-sm whitespace-nowrap text-muted">
              بديلتها {invoice.replacementNo}
            </span>
          )}
        </div>
      )
    },
  },
]
