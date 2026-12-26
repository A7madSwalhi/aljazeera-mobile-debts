import { toAmountText, toLatinDigits } from './components/digits.ts'
import type { Access } from './permissions.ts'
import { todayInShop } from './shop-date.ts'

export type ReportType = 'customers' | 'invoices' | 'collection' | 'ageing' | 'customer-details'

/**
 * The filters of a report as in the address of its page, which has the names and the values of the
 * API. Everything is text as typed. Empty means no filter.
 */
export type ReportFilters = {
  report: ReportType
  period: string
  from: string
  to: string
  customerId: string
  count: string
  amount: string
  basis: string
  status: string
  method: string
  /** Starts from 1, as people count. */
  page: number
}

type FilterName = Exclude<keyof ReportFilters, 'report' | 'page'>

/** In the order of the design, each with the sections that it lists (permissions.md). */
export const reports: Record<
  ReportType,
  { name: string; access: Access[]; filters: FilterName[] }
> = {
  customers: {
    name: 'الزبائن',
    access: ['CUSTOMERS:view'],
    filters: ['period', 'from', 'to', 'count', 'amount', 'basis', 'status'],
  },
  invoices: {
    name: 'الفواتير',
    access: ['INVOICES:view'],
    filters: ['period', 'from', 'to', 'customerId', 'amount', 'basis', 'status'],
  },
  collection: {
    name: 'التحصيل',
    access: ['PAYMENTS:view'],
    filters: ['period', 'from', 'to', 'customerId', 'amount', 'method'],
  },
  ageing: {
    name: 'أعمار الديون',
    access: ['CUSTOMERS:view'],
    filters: ['customerId', 'amount'],
  },
  'customer-details': {
    name: 'تفاصيل زبون',
    access: ['CUSTOMERS:view', 'INVOICES:view'],
    filters: ['period', 'from', 'to', 'customerId'],
  },
}

/** The first of each is what a report has without a choice, and is left out of the address. */
export const choices = {
  period: [
    { value: 'ALL', label: 'كل الفترات' },
    { value: 'TODAY', label: 'اليوم' },
    { value: 'MONTH', label: 'هذا الشهر' },
    { value: 'YEAR', label: 'هذه السنة' },
    { value: 'BETWEEN', label: 'بين تاريخين' },
  ],
  basis: [
    { value: 'REMAINING', label: 'المتبقي' },
    { value: 'TOTAL', label: 'مجموع الفواتير' },
  ],
  status: [
    { value: '', label: 'الكل' },
    { value: 'OPEN', label: 'عليها متبقٍ' },
    { value: 'LATE', label: 'متأخرة' },
    { value: 'DISCOUNTED', label: 'فيها خصم' },
  ],
  method: [
    { value: '', label: 'الكل' },
    { value: 'CASH', label: 'نقدًا' },
    { value: 'CLIQ', label: 'كليك' },
    { value: 'OTHER', label: 'أخرى' },
  ],
}

export const withoutFilters = (report: ReportType): ReportFilters => ({
  report,
  period: 'ALL',
  from: '',
  to: '',
  customerId: '',
  count: '',
  amount: '',
  basis: 'REMAINING',
  status: '',
  method: '',
  page: 1,
})

/**
 * Whatever is in the address, also what somebody broke or typed by hand. An unknown choice becomes
 * the usual one, which the page then shows. A wrong number stays, with its error at the field.
 */
export function readFilters(search: string, otherwise: ReportType): ReportFilters {
  const parameters = new URLSearchParams(search)
  const text = (name: string) => parameters.get(name)?.trim() ?? ''
  const choice = (name: keyof typeof choices) => {
    const values = choices[name].map(({ value }) => value)
    return values.includes(text(name)) ? text(name) : values[0]
  }
  const day = (name: string) => (isDay(text(name)) ? text(name) : '')
  const report = text('report')

  return onlyOf({
    report: Object.hasOwn(reports, report) ? (report as ReportType) : otherwise,
    period: choice('period'),
    from: day('from'),
    to: day('to'),
    // Any longer number is not one of ours, and does not fit in the server
    customerId: /^[1-9]\d{0,17}$/.test(text('customerId')) ? text('customerId') : '',
    count: toLatinDigits(text('count')),
    amount: toAmountText(text('amount')),
    basis: choice('basis'),
    status: choice('status'),
    method: choice('method'),
    page: /^[1-9]\d{0,5}$/.test(text('page')) ? Number(text('page')) : 1,
  })
}

/** The address of these filters, without what is not chosen. */
export function toSearch(filters: ReportFilters): string {
  const used = onlyOf(filters)
  const usual = withoutFilters(filters.report)
  const parameters = new URLSearchParams({ report: filters.report })
  for (const name of reports[filters.report].filters) {
    if (used[name] !== usual[name]) parameters.set(name, used[name])
  }
  if (used.page > 1) parameters.set('page', String(used.page))
  return `?${parameters}`
}

/** What the server is asked for. Its pages start from 0. */
export function toRequest(filters: ReportFilters): `/api/${string}` {
  const parameters = new URLSearchParams(toSearch(filters))
  parameters.delete('report')
  parameters.set('page', String(filters.page - 1))
  return `/api/reports/${filters.report}?${parameters}`
}

/** The same report as a file, with all its pages. */
export function toPdfRequest(filters: ReportFilters): `/api/${string}` {
  const parameters = new URLSearchParams(toSearch(filters))
  parameters.delete('report')
  parameters.delete('page')
  return `/api/reports/${filters.report}.pdf?${parameters}`
}

export const isFiltered = (filters: ReportFilters) =>
  toSearch({ ...filters, page: 1 }) !== toSearch(withoutFilters(filters.report))

/** The details are of one customer, who is not chosen yet. This is a question and not an error. */
export const needsCustomer = ({ report, customerId }: ReportFilters) =>
  report === 'customer-details' && customerId === ''

/** Between two days starts with this month, so that it is a report from its first moment. */
export function changePeriod<Filters extends Pick<ReportFilters, 'period' | 'from' | 'to'>>(
  filters: Filters,
  period: string,
): Filters {
  const today = todayInShop()
  return period === 'BETWEEN'
    ? { ...filters, period, from: `${today.slice(0, 8)}01`, to: today }
    : { ...filters, period }
}

/** The same checks as reports/ReportFilters on the server. */
export function checkFilters({ period, from, to, count, amount }: ReportFilters) {
  const errors: Partial<Record<FilterName, string>> = {}
  if (period === 'BETWEEN') {
    // As text, a later day is also a greater one
    if (!from) errors.from = 'اختر تاريخ البداية'
    else if (to && from > to) errors.from = 'اختر تاريخ بداية قبل تاريخ النهاية'
    if (!to) errors.to = 'اختر تاريخ النهاية'
  }
  if (!/^\d{0,9}$/.test(count)) errors.count = 'اكتب عدد الفواتير رقمًا صحيحًا'
  if (!/^(\d{1,9}(\.\d{1,3})?)?$/.test(amount))
    errors.amount = 'اكتب المبلغ رقمًا، بثلاث منازل عشرية كحد أقصى'
  return errors
}

/** Without the filters that this report does not have, and the days of another period. */
function onlyOf(filters: ReportFilters): ReportFilters {
  const kept = { ...withoutFilters(filters.report), page: filters.page }
  for (const name of reports[filters.report].filters) kept[name] = filters[name]
  return kept.period === 'BETWEEN' ? kept : { ...kept, from: '', to: '' }
}

function isDay(text: string) {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(text) || text < '0001') return false
  const day = new Date(`${text}T00:00:00Z`)
  return !Number.isNaN(day.getTime()) && day.toISOString().startsWith(text)
}
