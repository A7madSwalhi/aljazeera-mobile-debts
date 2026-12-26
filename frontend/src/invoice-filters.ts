import type { InvoiceStatus } from './invoice-words.ts'

/** The choices of the filter, in the order of the life of an invoice. */
export const invoiceStatuses: { value: InvoiceStatus; label: string }[] = [
  { value: 'UNPAID', label: 'غير مدفوعة' },
  { value: 'PARTIALLY_PAID', label: 'مدفوعة جزئيًا' },
  { value: 'PAID', label: 'مسددة' },
  { value: 'VOIDED', label: 'ملغاة' },
]

/** As in the address of the page and of GET /api/invoices. Empty means all. */
export type InvoiceFilters = { q: string; from: string; to: string; status: string }

export const noFilters: InvoiceFilters = { q: '', from: '', to: '', status: '' }

/** A longer year is also what a date field may hold. The server refuses it. */
const isDate = (text: string) => /^\d{4,6}-\d{2}-\d{2}$/.test(text)

/** What the address asks for. A value that the page could not have written counts as empty. */
export function readFilters(address: URLSearchParams): InvoiceFilters {
  const read = (name: string, isValid: (text: string) => boolean) => {
    const value = address.get(name) ?? ''
    return isValid(value) ? value : ''
  }
  return {
    q: read('q', () => true),
    from: read('from', isDate),
    to: read('to', isDate),
    status: read('status', (text) => invoiceStatuses.some(({ value }) => value === text)),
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
  for (const [name, value] of Object.entries(filters)) if (value) address.set(name, value)
  if (page > 0) address.set('page', String(page + 1))
  return address
}
