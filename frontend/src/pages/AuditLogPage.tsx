import { useEffect, useRef, useState } from 'react'
import { api, ApiError } from '../api/client.ts'
import {
  actorOf,
  auditActions,
  changesOf,
  subjectOf,
  type AuditEntry,
  type Change,
} from '../audit-log.ts'
import { Button } from '../components/Button.tsx'
import { Card } from '../components/Card.tsx'
import { Field } from '../components/Field.tsx'
import { LedgerTable, type LedgerColumn } from '../components/LedgerTable.tsx'
import { Pagination } from '../components/Pagination.tsx'
import { Select } from '../components/Select.tsx'
import { EmptyState, ErrorState, LoadingState } from '../components/states.tsx'
import { Page } from '../layout/Page.tsx'
import { can, type Access } from '../permissions.ts'
import { useCurrentUser } from '../session.ts'
import { formatMoment, todayInShop } from '../shop-date.ts'

/** After the last key, so that a word or a year is one request. */
const TYPING_DELAY = 300

/** As in the address of GET /api/audit-logs. Empty means all. */
type Filters = { q: string; userId: string; action: string; day: string }

const noFilters: Filters = { q: '', userId: '', action: '', day: '' }

/** The server leaves out the lines of a section that is closed to the user. */
const sections: Access[] = ['CUSTOMERS:view', 'PRODUCTS:view', 'INVOICES:view', 'PAYMENTS:view']

/** Who did what and when, with the values before and after (FR-17). Read only (BR-12). */
export function AuditLogPage({ title }: { title: string }) {
  const reader = useCurrentUser()
  const { list, users, failure, search, openPage, reload } = useAuditLog()
  const [filters, setFilters] = useState(noFilters)
  const searchField = useRef<HTMLInputElement>(null)
  const table = useRef<HTMLDivElement>(null)
  const typing = useRef<ReturnType<typeof setTimeout>>(undefined)

  useEffect(() => () => clearTimeout(typing.current), [])

  function filter(change: Partial<Filters>, delay = 0) {
    const next = { ...filters, ...change }
    setFilters(next)
    clearTimeout(typing.current)
    if (delay) typing.current = setTimeout(() => search(next), delay)
    else search(next)
  }

  function clear() {
    filter(noFilters)
    // The button is about to disappear
    searchField.current?.focus()
  }

  return (
    <Page title={title}>
      <Card flush>
        <div className="flex flex-wrap items-center gap-3 border-b border-line px-5 py-4">
          <Field
            ref={searchField}
            className="flex-[3_1_260px]"
            label="بحث في السجل"
            hideLabel
            type="search"
            placeholder="ابحث برقم الفاتورة أو الإيصال أو الاسم"
            value={filters.q}
            onChange={(q) => filter({ q }, TYPING_DELAY)}
          />
          <Select
            className="flex-[1_1_150px]"
            label="المستخدم"
            hideLabel
            options={[
              { value: '', label: 'كل المستخدمين' },
              ...users.map(({ id, fullName }) => ({ value: String(id), label: fullName })),
            ]}
            value={filters.userId}
            onChange={(userId) => filter({ userId })}
          />
          <Select
            className="flex-[1_1_140px]"
            label="نوع العملية"
            hideLabel
            options={[
              { value: '', label: 'كل العمليات' },
              ...Object.entries(auditActions).map(([value, { name }]) => ({ value, label: name })),
            ]}
            value={filters.action}
            onChange={(action) => filter({ action })}
          />
          <Field
            className="flex-[1_1_150px]"
            label="اليوم"
            hideLabel
            type="date"
            max={todayInShop()}
            value={filters.day}
            onChange={(day) => filter({ day }, TYPING_DELAY)}
          />
          {Object.values(filters).some(Boolean) && (
            <Button variant="secondary" className="px-4!" onClick={clear}>
              مسح الفلاتر
            </Button>
          )}
        </div>
        <div ref={table}>
          {failure ? (
            <ErrorState message={failure} onRetry={reload} />
          ) : !list ? (
            <LoadingState />
          ) : (
            <>
              {list.items.length > 0 ? (
                <LedgerTable
                  caption="سجل العمليات"
                  className="tablet:min-w-[860px]"
                  columns={columns}
                  rows={list.items}
                  rowKey={(entry) => entry.id}
                />
              ) : (
                <EmptyState message="لا توجد عملية مطابقة." />
              )}
              {list.total > list.size ? (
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
              ) : (
                <p role="status" className="border-t border-line px-5 py-3.5 text-muted">
                  عدد العمليات: {list.total}
                </p>
              )}
            </>
          )}
        </div>
      </Card>
      <p className="text-muted">
        السجل للقراءة فقط. لا يمكن تعديله أو حذفه من أي حساب.
        {!sections.every((access) => can(reader, access)) &&
          ' تظهر لك عمليات الأقسام المسموحة لك فقط.'}
      </p>
    </Page>
  )
}

type AuditList = { items: AuditEntry[]; page: number; size: number; total: number }
type LogUser = { id: number; fullName: string }

function useAuditLog() {
  const [list, setList] = useState<AuditList | null>(null)
  const [users, setUsers] = useState<LogUser[]>([])
  const [failure, setFailure] = useState('')
  const [query, setQuery] = useState({ filters: noFilters, page: 0 })
  const [attempt, setAttempt] = useState(0)

  useEffect(() => {
    const request = new AbortController()
    api.get<LogUser[]>('/api/audit-logs/users', request.signal).then(setUsers, () => {
      // The log itself still works, and "try again" asks for the users too
    })
    return () => request.abort()
  }, [attempt])

  useEffect(() => {
    const request = new AbortController()
    const parameters = new URLSearchParams({ ...query.filters, page: String(query.page) })
    api.get<AuditList>(`/api/audit-logs?${parameters}`, request.signal).then(
      (answer) => {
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
  }, [query, attempt])

  return {
    list,
    users,
    failure,
    search: (filters: Filters) => setQuery({ filters, page: 0 }),
    openPage: (page: number) => setQuery((current) => ({ ...current, page })),
    reload: () => setAttempt((current) => current + 1),
  }
}

// ---- table

const tones = { ok: 'text-ok', ink: 'text-ink', warn: 'text-warn', danger: 'text-danger' }

const columns: LedgerColumn<AuditEntry>[] = [
  {
    key: 'time',
    header: 'الوقت',
    className: 'tablet:w-[14%]',
    cell: ({ createdAt }) => {
      const [day, time] = formatMoment(createdAt).split('، ')
      return (
        <time
          dateTime={createdAt}
          className="flex flex-wrap items-baseline gap-x-2.5 tabular-nums tablet:flex-col"
        >
          <span>{day}</span> <span className="text-sm text-muted">{time}</span>
        </time>
      )
    },
  },
  {
    key: 'user',
    header: 'المستخدم',
    className: 'tablet:w-[15%]',
    cell: (entry) => <bdi className="min-w-0 wrap-anywhere">{actorOf(entry)}</bdi>,
  },
  {
    key: 'action',
    header: 'العملية',
    className: 'tablet:w-[12%]',
    cell: ({ action }) => (
      <span className={`font-semibold ${tones[auditActions[action]?.tone ?? 'ink']}`}>
        {auditActions[action]?.name ?? action}
      </span>
    ),
  },
  {
    key: 'subject',
    header: 'على',
    rowHeader: true,
    className: 'tablet:w-[22%]',
    cell: (entry) => <div className="min-w-0 wrap-anywhere">{subjectOf(entry)}</div>,
  },
  {
    key: 'changes',
    header: 'ما تغيّر',
    className: 'tablet:w-[37%]',
    cell: (entry) => {
      const changes = changesOf(entry)
      return changes.length === 0 ? null : (
        <div className="flex min-w-0 flex-col gap-1 text-start wrap-anywhere">
          {changes.map((change) => (
            <ChangeLine key={change.field} change={change} />
          ))}
        </div>
      )
    },
  },
]

function ChangeLine({ change: { label, before, after } }: { change: Change }) {
  return (
    <div>
      <span className="text-muted">
        <bdi>{label}</bdi>:
      </span>{' '}
      {before !== undefined && (
        <>
          <s className="text-muted">
            <Lines words={before} />
          </s>{' '}
          صار{' '}
        </>
      )}
      <strong className="font-semibold">
        <Lines words={after} />
      </strong>
    </div>
  )
}

/** A list has a line for each of its parts. */
function Lines({ words }: { words: Change['after'] }) {
  if (typeof words === 'string') return <bdi>{words}</bdi>
  // Nothing tells the parts apart but their text, and it does not change
  return words.map((line, index) => (
    <span key={index} className="block">
      {line}
    </span>
  ))
}
