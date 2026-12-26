/** An invoice, and an old debt, whose name is masculine. */
type Kind = { type: 'SALE' | 'OPENING_BALANCE' }

export type InvoiceStatus = 'UNPAID' | 'PARTIALLY_PAID' | 'PAID' | 'VOIDED'

export const isOldDebt = ({ type }: Kind) => type === 'OPENING_BALANCE'

export const invoiceName = (invoice: Kind, number: number) =>
  `${isOldDebt(invoice) ? 'دين قديم' : 'فاتورة'} ${number}`

const statuses = {
  UNPAID: ['warn', 'غير مدفوعة', 'غير مدفوع'],
  PARTIALLY_PAID: ['warn', 'مدفوعة جزئيًا', 'مدفوع جزئيًا'],
  PAID: ['ok', 'مسددة', 'مسدد'],
  VOIDED: ['danger', 'ملغاة', 'ملغى'],
} as const

export function statusWords(invoice: Kind & { status: InvoiceStatus }) {
  const [tone, ofInvoice, ofDebt] = statuses[invoice.status]
  return { tone, word: isOldDebt(invoice) ? ofDebt : ofInvoice }
}
