import { useEffect, useRef, useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import { api, ApiError } from '../api/client.ts'
import { Badge } from '../components/Badge.tsx'
import { Button } from '../components/Button.tsx'
import { Card } from '../components/Card.tsx'
import { Field } from '../components/Field.tsx'
import { LedgerTable, type LedgerColumn } from '../components/LedgerTable.tsx'
import { Money } from '../components/Money.tsx'
import { Pagination } from '../components/Pagination.tsx'
import { Select } from '../components/Select.tsx'
import { EmptyState, ErrorState, LoadingState } from '../components/states.tsx'
import {
  invoiceStatuses,
  noFilters,
  readFilters,
  readPage,
  toAddress,
  type InvoiceFilters,
} from '../invoice-filters.ts'
import { invoiceName, isOldDebt, statusWords, type InvoiceStatus } from '../invoice-words.ts'
import { Page } from '../layout/Page.tsx'
import { usePermission } from '../permissions.ts'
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
}

type InvoiceList = { items: InvoiceLine[]; page: number; size: number; total: number }

/** All the invoices and old debts, found by number, customer or amount (FR-22). */
export function InvoicesPage({ title }: { title: string }) {
  const canSeeCustomers = usePermission('CUSTOMERS:view')
  const { filters, asked, change, openPage } = useAddress()
  const { list, isFiltered, failure, reload } = useInvoices(asked)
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
    <Page title={title}>
      <Card flush>
        <div className="flex flex-wrap items-end gap-3 border-b border-line px-5 py-4">
          <Field
            ref={searchField}
            className="basis-full"
            label="بحث في الفواتير"
            type="search"
            // The server does not look at the phones for the others
            hint={
              canSeeCustomers
                ? 'رقم الفاتورة، أو اسم الزبون، أو هاتفه (4 أرقام أو أكثر)، أو المبلغ: المجموع أو المتبقي'
                : 'رقم الفاتورة، أو اسم الزبون، أو المبلغ: المجموع أو المتبقي'
            }
            value={filters.q}
            onChange={(q) => change({ q }, TYPING_DELAY)}
          />
          <Field
            className="flex-[1_1_150px]"
            label="من تاريخ"
            type="date"
            max={todayInShop()}
            error={failure?.errors.from}
            value={filters.from}
            onChange={(from) => change({ from }, TYPING_DELAY)}
          />
          <Field
            className="flex-[1_1_150px]"
            label="إلى تاريخ"
            type="date"
            max={todayInShop()}
            error={failure?.errors.to}
            value={filters.to}
            onChange={(to) => change({ to }, TYPING_DELAY)}
          />
          <Select
            className="flex-[1_1_170px]"
            label="الحالة"
            options={[{ value: '', label: 'كل الحالات' }, ...invoiceStatuses]}
            value={filters.status}
            onChange={(status) => change({ status })}
          />
          {Object.values(filters).some(Boolean) && (
            <Button variant="secondary" className="px-4!" onClick={clear}>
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
                    isFiltered
                      ? 'لا توجد فاتورة مطابقة. جرّب رقمًا أو اسمًا أو مبلغًا آخر، أو غيّر الفلاتر.'
                      : 'لا توجد فواتير بعد.'
                  }
                />
              )}
              {list.items.length > 0 && list.total > list.size ? (
                <Pagination
                  page={list.page}
                  size={list.size}
                  total={list.total}
                  onChange={turnTo}
                />
              ) : (
                <p role="status" className="border-t border-line px-5 py-3.5 text-muted">
                  عدد النتائج: {list.total}
                </p>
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
    isFiltered: Boolean(answer?.asked),
    failure,
    reload: () => setAttempt((current) => current + 1),
  }
}

// ---- table

const columns: LedgerColumn<InvoiceLine>[] = [
  {
    key: 'number',
    header: 'الرقم',
    rowHeader: true,
    cell: (invoice) => (
      <Link
        to={`/invoices/${invoice.id}`}
        className="inline-flex min-h-11 min-w-11 items-center tabular-nums"
      >
        {isOldDebt(invoice) ? invoiceName(invoice, invoice.invoiceNo) : invoice.invoiceNo}
      </Link>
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
    // Without a least width a long name breaks inside its words on a tablet
    className: 'tablet:w-[24%] tablet:min-w-36',
    // Leads to the account of the customer once it exists (S-30)
    cell: ({ customerName }) => <bdi className="min-w-0 wrap-anywhere">{customerName}</bdi>,
  },
  {
    key: 'total',
    header: 'المجموع (د.أ)',
    cell: ({ totalAmount, status }) => {
      const money = <Money amount={totalAmount} currency={false} />
      // The status says to a screen reader that it does not count
      return status === 'VOIDED' ? <s className="text-muted">{money}</s> : money
    },
  },
  {
    key: 'paid',
    header: 'المدفوع (د.أ)',
    cell: ({ paid }) => (paid === null ? null : <Money amount={paid} currency={false} />),
  },
  {
    key: 'remaining',
    header: 'المتبقي (د.أ)',
    cell: ({ remaining }) =>
      remaining === null ? null : (
        <Money amount={remaining} currency={false} className="font-bold" />
      ),
  },
  {
    key: 'status',
    header: 'الحالة',
    cell: (invoice) => {
      const { tone, word } = statusWords(invoice)
      return <Badge tone={tone}>{word}</Badge>
    },
  },
]
