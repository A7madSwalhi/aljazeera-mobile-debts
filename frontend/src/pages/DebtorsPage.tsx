import { useEffect, useRef, useState, type ReactNode } from 'react'
import { Link } from 'react-router'
import { api, ApiError } from '../api/client.ts'
import { Badge } from '../components/Badge.tsx'
import { buttonClass } from '../components/button-class.ts'
import { Button } from '../components/Button.tsx'
import { Card } from '../components/Card.tsx'
import { Field } from '../components/Field.tsx'
import { LedgerTable, type LedgerColumn } from '../components/LedgerTable.tsx'
import { Money } from '../components/Money.tsx'
import { Pagination } from '../components/Pagination.tsx'
import { Phone } from '../components/Phone.tsx'
import { EmptyState, ErrorState, LoadingState } from '../components/states.tsx'
import { useDocumentTitle } from '../layout/use-document-title.ts'
import { usePermission } from '../permissions.ts'
import { formatDate } from '../shop-date.ts'

/** After the last key, so that a word is one request. */
const SEARCH_DELAY = 300

type Debtor = {
  id: number
  fullName: string
  phone: string
  /** Null for who never paid, and for a reader who may not see payments. */
  lastPayment: string | null
  /** Decided by the server (BR-21). */
  late: boolean
  remaining: string
}

type Totals = {
  debt: string
  lateDebt: string
  /** Null for a reader who may not see payments. */
  collectedToday: string | null
  debtors: number
}

type Debtors = { totals: Totals; items: Debtor[]; page: number; size: number; total: number }

/** The home page: who owes, how much, and who is late (UC-07). */
export function DebtorsPage({ title }: { title: string }) {
  useDocumentTitle(title)
  const canSell = usePermission('INVOICES:create')
  const { list, query, failure, search, openPage, reload } = useDebtors()
  const [text, setText] = useState('')
  const [lateOnly, setLateOnly] = useState(false)
  const table = useRef<HTMLDivElement>(null)
  const typing = useRef<ReturnType<typeof setTimeout>>(undefined)

  useEffect(() => () => clearTimeout(typing.current), [])

  function type(value: string) {
    setText(value)
    clearTimeout(typing.current)
    typing.current = setTimeout(() => search(value, lateOnly), SEARCH_DELAY)
  }

  function toggleLate() {
    // With what is typed, also when its delay has not ended
    clearTimeout(typing.current)
    setLateOnly(!lateOnly)
    search(text, !lateOnly)
  }

  return (
    <>
      <Summary totals={list?.totals} />
      <Card flush>
        <div className="flex flex-wrap items-center gap-3 border-b border-line px-5 py-4">
          <Field
            className="flex-[1_1_260px]"
            label="بحث في المدينين"
            hideLabel
            type="search"
            placeholder="اسم الزبون أو رقم الهاتف"
            value={text}
            onChange={type}
          />
          <Button
            variant="secondary"
            className="px-4!"
            aria-pressed={lateOnly}
            onClick={toggleLate}
          >
            المتأخرون فقط
          </Button>
          {canSell && (
            <Link to="/invoices/new" className={buttonClass('primary', 'hover:text-paper')}>
              فاتورة جديدة
            </Link>
          )}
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
                <DebtorTable list={list} />
              ) : (
                <EmptyState message={whyEmpty(query)} />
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
    </>
  )
}

type Query = { q: string; late: boolean; page: number }

function whyEmpty({ q, late }: Query) {
  if (q.trim())
    return late
      ? 'لا يوجد زبون متأخر مطابق. جرّب اسمًا أو رقمًا آخر.'
      : 'لا يوجد زبون مطابق. جرّب اسمًا أو رقمًا آخر.'
  return late ? 'لا يوجد زبون متأخر.' : 'لا توجد ديون على الزبائن.'
}

function useDebtors() {
  /** The answer with the question it answers. */
  const [answer, setAnswer] = useState<{ list: Debtors; query: Query } | null>(null)
  const [failure, setFailure] = useState('')
  const [query, setQuery] = useState<Query>({ q: '', late: false, page: 0 })

  useEffect(() => {
    const request = new AbortController()
    const { q, late, page } = query
    const parameters = new URLSearchParams({ q, late: String(late), page: String(page) })
    api.get<Debtors>(`/api/debtors?${parameters}`, request.signal).then(
      (list) => {
        setAnswer({ list, query })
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
    list: answer?.list,
    query: answer?.query ?? query,
    failure,
    search: (q: string, late: boolean) => setQuery({ q, late, page: 0 }),
    openPage: (page: number) => setQuery((current) => ({ ...current, page })),
    reload: () => setQuery((current) => ({ ...current })),
  }
}

// ---- totals

/** Of the whole shop, whatever the search. The heading is there before the answer. */
function Summary({ totals }: { totals?: Totals }) {
  return (
    <section
      aria-label="ملخص الديون"
      className="flex flex-wrap items-end justify-between gap-x-8 gap-y-6"
    >
      <div className="min-w-0">
        <h1 className="text-[34px] leading-normal">إجمالي الديون على الزبائن</h1>
        <p
          // From a million on, 56 pixels do not fit on a phone
          className={`min-h-[1.2em] leading-tight font-bold ${
            (totals?.debt.length ?? 0) > 10 ? 'text-[min(56px,10vw)]' : 'text-[min(56px,14.4vw)]'
          }`}
        >
          {totals && <Money amount={totals.debt} />}
        </p>
      </div>
      {totals && (
        <dl className="m-1 flex flex-wrap border border-line outline outline-offset-3 outline-line">
          <Total label="المتأخر">
            <Money amount={totals.lateDebt} currency={false} />
          </Total>
          {totals.collectedToday !== null && (
            <Total label="تحصيل اليوم">
              <Money amount={totals.collectedToday} currency={false} />
            </Total>
          )}
          <Total label="المدينون">
            <span className="tabular-nums">{totals.debtors}</span>
          </Total>
        </dl>
      )}
    </section>
  )
}

function Total({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div className="flex-auto border-line px-4 py-3 not-first:border-s">
      <dt className="text-[15px]">{label}</dt>
      <dd className="text-[25px] font-bold">{children}</dd>
    </div>
  )
}

// ---- table

const late = <Badge tone="warn">متأخر</Badge>

const lastPayment: LedgerColumn<Debtor> = {
  key: 'last',
  header: 'آخر دفعة',
  cell: (debtor) => (
    <div className="flex flex-wrap items-center gap-x-2.5 gap-y-1">
      <span className="tabular-nums">
        {debtor.lastPayment ? formatDate(debtor.lastPayment) : 'لم يدفع بعد'}
      </span>
      {debtor.late && late}
    </div>
  ),
}

/** In place of the last payment, for a reader who may not see payments. */
const status: LedgerColumn<Debtor> = {
  key: 'status',
  header: 'الحالة',
  cell: (debtor) => (debtor.late ? late : null),
}

const action: LedgerColumn<Debtor> = {
  key: 'action',
  header: 'الإجراء',
  cell: ({ id, fullName }) => (
    <Link
      to={`/payments/new?customer=${id}`}
      aria-label={`تسجيل دفعة من ${fullName}`}
      className="inline-flex min-h-11 items-center font-bold whitespace-nowrap"
    >
      تسجيل دفعة
    </Link>
  ),
}

function DebtorTable({ list }: { list: Debtors }) {
  const canSeePayments = usePermission('PAYMENTS:view')
  const canPay = usePermission('PAYMENTS:create')
  const columns: LedgerColumn<Debtor>[] = [
    {
      key: 'no',
      header: 'م',
      tableOnly: true,
      cell: (debtor) => (
        <span className="tabular-nums">
          {list.page * list.size + list.items.indexOf(debtor) + 1}
        </span>
      ),
    },
    {
      key: 'customer',
      header: 'الزبون',
      rowHeader: true,
      className: 'tablet:w-[24%]',
      // Leads to the account of the customer once it exists (S-30)
      cell: ({ fullName }) => <bdi className="min-w-0 wrap-anywhere">{fullName}</bdi>,
    },
    { key: 'phone', header: 'الهاتف', cell: ({ phone }) => <Phone number={phone} /> },
    canSeePayments ? lastPayment : status,
    {
      key: 'remaining',
      header: 'المتبقي (د.أ)',
      cell: ({ remaining }) => (
        <Money amount={remaining} currency={false} className="text-xl font-bold" />
      ),
    },
    ...(canPay ? [action] : []),
  ]
  return (
    <LedgerTable
      caption="المدينون"
      columns={columns}
      rows={list.items}
      rowKey={(debtor) => debtor.id}
    />
  )
}
