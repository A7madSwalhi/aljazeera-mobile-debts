import { useAnswer } from '../api/use-answer.ts'
import type { PaymentMethod } from '../payment-methods.ts'

type Reference = { id: number; invoiceNo: number }

export type Item = {
  id: number
  productId: number
  description: string
  /** Null for a user who may not see products. */
  category: string | null
  quantity: number
  unitPrice: string
  listPrice: string | null
  /** For one piece. Null if it was not sold below the original price. */
  discount: string | null
  lineTotal: string
}

export type Receipt = {
  id: number
  receiptNo: number
  paidAt: string
  method: PaymentMethod
  amount: string
  remainingAfter: string
  first: boolean
  /** The receipt of the voided payment that this one corrects. */
  replacesNo: number | null
}

export type VoidedReceipt = {
  id: number
  receiptNo: number
  paidAt: string
  method: PaymentMethod
  /** What had gone to this invoice. */
  amount: string
  reason: string
  /** The receipt that corrected it. */
  replacementNo: number | null
}

export type Voided = {
  at: string
  by: string
  reason: string
  replacement: Reference | null
}

/** The answer of GET /api/invoices/{id}. Everything is computed by the server. */
export type Invoice = {
  id: number
  invoiceNo: number
  type: 'SALE' | 'OPENING_BALANCE'
  status: 'UNPAID' | 'PARTIALLY_PAID' | 'PAID' | 'VOIDED'
  customerId: number
  customerName: string
  invoiceDate: string
  dueDate: string | null
  notes: string | null
  totalAmount: string
  /** Null for a voided invoice, as `remaining` is. */
  paid: string | null
  remaining: string | null
  discountTotal: string | null
  items: Item[]
  /** Null for a user who may not see payments. */
  payments: Receipt[] | null
  /** They count no more, and stay visible. Null as `payments` is. */
  voidedPayments: VoidedReceipt[] | null
  voided: Voided | null
  /** The voided invoice that this one corrects. */
  replaces: Reference | null
}

/** BR-06, in the words of the server. */
export const hasPayments = (operation: 'إلغاء' | 'تصحيح') =>
  `لا يمكن ${operation} الفاتورة لأن عليها دفعات. ألغِ دفعاتها أولًا من حساب الزبون.`

/** Any longer number is not one of ours, and does not fit in the server. */
export const isInvoiceId = (id: string) => /^[1-9]\d{0,17}$/.test(id)

export function useInvoice(id: string) {
  const { answer: invoice, ...rest } = useAnswer<Invoice>(`/api/invoices/${id}`)
  return { invoice, ...rest }
}
