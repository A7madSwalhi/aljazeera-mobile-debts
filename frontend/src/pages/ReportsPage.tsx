import { useEffect, useRef, useState } from 'react'
import { useLocation, useNavigate } from 'react-router'
import { api, ApiError } from '../api/client.ts'
import { Button } from '../components/Button.tsx'
import { Card } from '../components/Card.tsx'
import { Pagination } from '../components/Pagination.tsx'
import { EmptyState, ErrorState, LoadingState } from '../components/states.tsx'
import { Page } from '../layout/Page.tsx'
import { useLeaving } from '../leaving.ts'
import { can } from '../permissions.ts'
import {
  checkFilters,
  isFiltered,
  needsCustomer,
  readFilters,
  reports,
  toPdfRequest,
  toRequest,
  toSearch,
  withoutFilters,
  type ReportFilters,
  type ReportType,
} from '../report-filters.ts'
import { useCurrentUser } from '../session.ts'
import type { CustomerChoice } from './CustomerPicker.tsx'
import { PdfDownload } from './PdfDownload.tsx'
import { ReportFilterFields } from './ReportFilterFields.tsx'
import { ReportInvoices } from './ReportInvoices.tsx'
import { ReportTable, ReportTotals, type Report } from './ReportTable.tsx'

/** After the last key, so that a number is one report and one step of the back button. */
const TYPING_DELAY = 400

const ofInvoices = 'الفترة محسوبة على تاريخ الفاتورة، والمدفوع والمتبقي حتى اليوم.'
const notes: Record<ReportType, string> = {
  customers: ofInvoices,
  invoices: ofInvoices,
  collection: 'الفترة محسوبة على تاريخ الدفع.',
  ageing: 'العمر محسوب من تاريخ الفاتورة حتى اليوم، على المتبقي منها فقط.',
  'customer-details': ofInvoices,
}

const types = Object.keys(reports) as ReportType[]

/** The reports (UC-10). The address has all the filters, so a link or a reload shows the same. */
export function ReportsPage({ title }: { title: string }) {
  const reader = useCurrentUser()
  const allowed = types.filter((type) =>
    reports[type].access.every((access) => can(reader, access)),
  )
  const { filters, typed, change, openPage } = useFilters(allowed[0] ?? 'customers')
  const isAllowed = allowed.includes(filters.report)
  const problems = checkFilters(filters)
  const isValid = Object.keys(problems).length === 0
  const isReady = isValid && !needsCustomer(filters)
  const search = toSearch(filters)
  const { report, failure, errors, reload } = useReport(
    isAllowed && isReady ? toRequest(filters) : null,
    search,
  )
  const [chosen, setChosen] = useState<CustomerChoice | null>(null)
  const fields = useRef<HTMLDivElement>(null)
  const lines = useRef<HTMLDivElement>(null)

  // The answer to other filters stays while the next one is on its way, but not of another report
  const shown = isReady && report?.type === filters.report ? report : null
  const isAfterLast = shown?.search === search && shown.items.length === 0 && shown.total > 0
  const lastPage = shown ? Math.ceil(shown.total / shown.size) : 1

  useEffect(() => {
    // A link to a page that the report no longer has
    if (isAfterLast) openPage(lastPage, true)
  })

  function clear() {
    change(withoutFilters(filters.report))
    // The button is about to disappear
    fields.current?.querySelector<HTMLElement>('select, input')?.focus()
  }

  const pagination = shown && shown.total > shown.size && (
    <Pagination
      page={shown.page}
      size={shown.size}
      total={shown.total}
      onChange={(page) => {
        openPage(page + 1)
        // The buttons are under the lines, and the next page is read from its top
        lines.current?.scrollIntoView({ block: 'start' })
      }}
    />
  )

  const pdf = toPdfRequest(filters)

  return (
    <Page
      title={title}
      action={
        isAllowed && (
          <PdfDownload
            // Other filters are another file, and what is said about this one is over
            key={pdf}
            path={pdf}
            align="end"
            // Only what the page shows: not while a number is typed or the answer is on its way
            disabled={
              shown?.search !== search ||
              toSearch(typed) !== search ||
              shown.total === 0 ||
              failure !== ''
            }
          />
        )
      }
    >
      {allowed.length > 0 && (
        <div role="group" aria-label="نوع التقرير" className="flex flex-wrap gap-2.5">
          {allowed.map((type) => (
            <Button
              key={type}
              variant={type === filters.report ? 'primary' : 'secondary'}
              className="px-5!"
              aria-pressed={type === filters.report}
              onClick={() => change({ ...typed, report: type })}
            >
              {reports[type].name}
            </Button>
          ))}
        </div>
      )}
      {!isAllowed ? (
        <Card>
          <p>
            {allowed.length > 0
              ? 'لا تملك صلاحية لهذا التقرير، لأن القسم الذي يعرضه مغلق أمامك. اختر تقريرًا آخر، أو اطلب الصلاحية من صاحب المحل.'
              : 'لا يوجد تقرير متاح لحسابك، لأن كل تقرير يحتاج مشاهدة القسم الذي يعرضه: الزبائن أو الفواتير أو الدفعات. اطلب الصلاحية من صاحب المحل.'}
          </p>
        </Card>
      ) : (
        <>
          <Card className="flex flex-col gap-4">
            <div ref={fields} className="flex flex-wrap items-start gap-x-5 gap-y-4">
              <ReportFilterFields
                key={filters.report}
                filters={typed}
                errors={{ ...errors, ...problems }}
                customer={[chosen, report?.customer].find(
                  (customer) => String(customer?.id) === typed.customerId,
                )}
                onChange={(next) => change(next)}
                onType={(next) => change(next, TYPING_DELAY)}
                onChoose={(customer) => {
                  setChosen(customer)
                  change({ ...typed, customerId: customer ? String(customer.id) : '' })
                }}
              />
              {isFiltered(typed) && (
                // Beside the fields and not beside their labels
                <Button variant="secondary" className="self-end px-4!" onClick={clear}>
                  مسح الفلاتر
                </Button>
              )}
            </div>
            <p role="status" className="text-muted wrap-anywhere">
              {shown && !failure && (
                <>
                  يعرض التقرير:{' '}
                  {shown.filters.map((words, index) => (
                    <span key={words}>
                      {index > 0 && '، '}
                      <bdi>{words}</bdi>
                    </span>
                  ))}
                </>
              )}
            </p>
          </Card>
          {!isValid ? null : needsCustomer(filters) ? (
            <Card>
              <EmptyState message="اختر زبونًا من الفلاتر لعرض تفاصيله." />
            </Card>
          ) : failure ? (
            <Card>
              <ErrorState message={failure} onRetry={reload} />
            </Card>
          ) : !shown ? (
            <Card>
              <LoadingState />
            </Card>
          ) : (
            <>
              <ReportTotals report={shown} />
              <div ref={lines} className="flex min-w-0 scroll-mt-4 flex-col gap-7">
                {shown.items.length === 0 ? (
                  <Card flush>
                    <EmptyState
                      message={
                        shown.type === 'customer-details'
                          ? 'لا توجد فواتير لهذا الزبون في الفترة المختارة.'
                          : 'لا توجد نتائج بهذه الفلاتر.'
                      }
                    />
                  </Card>
                ) : shown.type === 'customer-details' ? (
                  <>
                    <ReportInvoices invoices={shown.items} />
                    {pagination && <Card flush>{pagination}</Card>}
                  </>
                ) : (
                  <Card flush>
                    <ReportTable report={shown} />
                    {pagination}
                  </Card>
                )}
              </div>
              <p className="text-muted">{notes[filters.report]}</p>
            </>
          )}
        </>
      )}
    </Page>
  )
}

/**
 * The address decides what the report shows. What the user types is a step ahead of it, until the
 * typing stops and the new address is open.
 */
function useFilters(otherwise: ReportType) {
  const navigate = useNavigate()
  const { search } = useLocation()
  const filters = readFilters(search, otherwise)
  const address = toSearch(filters)
  const [typed, setTyped] = useState(filters)
  /** The last address that this page knows of. Another one comes from the back button or a link. */
  const known = useRef(address)
  const typing = useRef<ReturnType<typeof setTimeout>>(undefined)

  useEffect(() => () => clearTimeout(typing.current), [])
  const leaving = useLeaving()
  useEffect(() => {
    if (leaving) clearTimeout(typing.current)
  }, [leaving])

  useEffect(() => {
    if (address === known.current) return
    known.current = address
    clearTimeout(typing.current)
    setTyped(readFilters(address, otherwise))
  }, [address, otherwise])

  function open(next: ReportFilters, replace = false) {
    const nextAddress = toSearch(next)
    if (nextAddress === known.current) return
    known.current = nextAddress
    void navigate(nextAddress, { replace, preventScrollReset: true })
  }

  return {
    filters,
    typed,
    /** Another filter starts from the first page. */
    change(next: ReportFilters, delay = 0) {
      const first = { ...next, page: 1 }
      setTyped(first)
      clearTimeout(typing.current)
      if (delay) typing.current = setTimeout(() => open(first), delay)
      else open(first)
    },
    openPage: (page: number, replace?: boolean) => open({ ...filters, page }, replace),
  }
}

/**
 * @param path null while the filters are wrong, or the report is closed to the reader
 * @param search the address of the page that asks
 */
function useReport(path: `/api/${string}` | null, search: string) {
  const [report, setReport] = useState<(Report & { search: string }) | null>(null)
  const [failed, setFailed] = useState<{ search: string; error: unknown } | null>(null)
  const [attempt, setAttempt] = useState(0)

  useEffect(() => {
    if (path === null) return
    const request = new AbortController()
    const type = readFilters(search, 'customers').report
    api.get<Omit<Report, 'type'>>(path, request.signal).then(
      (answer) => {
        setReport({ ...answer, type, search } as Report & { search: string })
        setFailed(null)
      },
      (error: unknown) => {
        if (!request.signal.aborted) setFailed({ search, error })
      },
    )
    // A newer report is on its way, or the page is closed
    return () => request.abort()
  }, [path, search, attempt])

  const error = failed?.search === search ? failed.error : null
  return {
    report,
    failure: error === null ? '' : error instanceof ApiError ? error.message : String(error),
    /** Such as a customer who does not exist. */
    errors: error instanceof ApiError ? error.errors : {},
    reload: () => setAttempt((current) => current + 1),
  }
}
