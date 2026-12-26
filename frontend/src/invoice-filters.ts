import type { InvoiceStatus } from './invoice-words.ts'
import { choices } from './report-filters.ts'

/** The choices of the filter, in the order of the life of an invoice. */
export const invoiceStatuses: { value: InvoiceStatus; label: string }[] = [
  { value: 'UNPAID', label: 'غير مدفوعة' },
  { value: 'PARTIALLY_PAID', label: 'مدفوعة جزئيًا' },
  { value: 'PAID', label: 'مسددة' },
  { value: 'VOIDED', label: 'ملغاة' },
]

/** As in the address of the page and of GET /api/invoices. The days are for BETWEEN only. */
export type InvoiceFilters = { q: string; status: string; period: string; from: string; to: string }

export const noFilters: InvoiceFilters = { q: '', status: '', period: 'ALL', from: '', to: '' }

const names = Object.keys(noFilters) as (keyof InvoiceFilters)[]

export const isFiltered = (filters: InvoiceFilters) =>
  names.some((name) => filters[name] !== noFilters[name])

/** A longer year is also what a date field may hold. The server refuses it. */
const isDate = (text: string) => /^\d{4,6}-\d{2}-\d{2}$/.test(text)

/** What the address asks for. A value that the page could not have written counts as empty. */
export function readFilters(address: URLSearchParams): InvoiceFilters {
  const read = (name: string, isValid: (text: string) => boolean) => {
    const value = address.get(name) ?? ''
    return isValid(value) ? value : ''
  }
  const period =
    read('period', (text) => choices.period.some(({ value }) => value === text)) || noFilters.period
  const isBetween = period === 'BETWEEN'
  return {
    q: read('q', () => true),
    status: read('status', (text) => invoiceStatuses.some(({ value }) => value === text)),
    period,
    from: isBetween ? read('from', isDate) : '',
    to: isBetween ? read('to', isDate) : '',
  }
}

/** From 0, as in the API. The address counts from 1, as people do. */
export function readPage(address: URLSearchParams): number {
  const page = address.get('page') ?? ''
  return /^[1-9]\d{0,5}$/.test(page) ? Number(page) - 1 : 0
}

/** Only what is in use, so that the plain list has a plain address. */
export function toAddress(filters: InvoiceFilters, page = 0): URLSearchParams {
  const address = new URLSearchParams()
  for (const name of names) {
    const isUsed = filters.period === 'BETWEEN' || (name !== 'from' && name !== 'to')
    if (isUsed && filters[name] !== noFilters[name]) address.set(name, filters[name])
  }
  if (page > 0) address.set('page', String(page + 1))
  return address
}
