import { useAnswer } from '../api/use-answer.ts'
import type { InvoiceStatus } from '../invoice-words.ts'
import type { PaymentMethod } from '../payment-methods.ts'

type Reference = { id: number; number: number }

/** What an invoice or a payment has when it is voided or corrected. It stays in the lists. */
type Correctable = {
  /** Null for one that counts. */
  voidReason: string | null
  /** The voided one that this one corrects. */
  replaces: Reference | null
  /** The one that corrected this one. */
  replacement: Reference | null
}

type InvoiceType = 'SALE' | 'OPENING_BALANCE'

export type InvoiceLine = Correctable & {
  id: number
  invoiceNo: number
  type: InvoiceType
  status: InvoiceStatus
  invoiceDate: string
  totalAmount: string
  /** Null for a voided invoice. */
  remaining: string | null
  /** Of an old debt only. */
  notes: string | null
  items: string[]
  /** One of the items was sold below its original price. */
  discounted: boolean
}

export type PaymentLine = Correctable & {
  id: number
  receiptNo: number
  paidAt: string
  method: PaymentMethod
  amount: string
  first: boolean
  allocations: { invoiceId: number; invoiceNo: number; type: InvoiceType; amount: string }[]
}

export type Movement = Correctable & {
  type: InvoiceType | 'PAYMENT' | 'FIRST_PAYMENT'
  id: number
  number: number
  date: string
  amount: string
  /** Unchanged by a voided movement. */
  balanceAfter: string
}

export type PageOf<Line> = { items: Line[]; page: number; size: number; total: number }

/** The answer of GET /api/customers/{id}. All of it is from one moment. */
export type CustomerAccount = {
  id: number
  fullName: string
  phone: string
  active: boolean
  remaining: string
  /** Null for a user who may not see invoices, as `paid` and `invoices` are. */
  invoiced: string | null
  paid: string | null
  /** The latest first. */
  invoices: PageOf<InvoiceLine> | null
  /** The latest first. Null for a user who may not see payments. */
  payments: PageOf<PaymentLine> | null
  /** The oldest first. Null for a user who may not see both. */
  statement: PageOf<Movement> | null
}

export type AccountPages = {
  invoicesPage: number
  paymentsPage: number
  /** Undefined for the last page, which ends with the balance of today. */
  statementPage?: number
}

export function useCustomer(
  id: string,
  { invoicesPage, paymentsPage, statementPage }: AccountPages,
) {
  const parameters = new URLSearchParams({
    invoicesPage: String(invoicesPage),
    paymentsPage: String(paymentsPage),
    ...(statementPage !== undefined && { statementPage: String(statementPage) }),
  })
  const { answer: account, ...rest } = useAnswer<CustomerAccount>(
    `/api/customers/${id}?${parameters}`,
  )
  return { account, ...rest }
}
